package com.ashkanrafiee.balance;

import android.content.Context;
import java.util.Calendar;
import java.util.Locale;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Export only explicitly identified destination and best available event time, never raw SMS. */
final class SheetsDetails {
    private static final Pattern CLOCK=Pattern.compile("(?<![0-9])([0-9]{1,2}):([0-9]{2})(?::([0-9]{2}))?(?![0-9])");
    private static final Pattern LABEL=Pattern.compile("(?m)^\\s*(?:شماره\\s*)?(کارت\\s*مقصد|حساب\\s*مقصد|شبا\\s*مقصد|مقصد|نام\\s*پذیرنده|پذیرنده|نام\\s*گیرنده|گیرنده)\\s*[:：]\\s*([^\\r\\n]+)$");
    private static final Pattern LONG_NUMBER=Pattern.compile("(?<![0-9])[0-9][0-9\\s*\\-]{5,}[0-9](?![0-9])");
    private static final Pattern SENSITIVE=Pattern.compile("(?i)(?:https?://|www\\.|رمز|کد\\s*(?:تایید|تأیید|یکبار|یک\\s*بار)|otp|cvv)");
    final String time;
    final String destination;
    SheetsDetails(String time,String destination){this.time=time;this.destination=destination;}
    static String fullDate(JalaliCalendar j) {
        return String.format(Locale.ROOT,"%04d/%02d/%02d",j.year,j.month,j.day);
    }
    static String timeAt(long millis,boolean seconds) {
        Calendar c=Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"));
        c.setTimeInMillis(millis);
        return seconds?String.format(Locale.ROOT,"%02d:%02d:%02d",c.get(Calendar.HOUR_OF_DAY),c.get(Calendar.MINUTE),c.get(Calendar.SECOND)):
            String.format(Locale.ROOT,"%02d:%02d",c.get(Calendar.HOUR_OF_DAY),c.get(Calendar.MINUTE));
    }
    static String safeDestination(String value) {
        if(value==null) return null;
        String s=Digits.ascii(value).trim().replaceAll("[\\p{Cc}\\p{Cf}]"," ").replaceAll("\\s+"," ");
        if(s.isEmpty()||s.length()>120||SENSITIVE.matcher(s).find()) return null;
        Matcher m=LONG_NUMBER.matcher(s);
        StringBuffer out=new StringBuffer();
        while(m.find()){
            String digits=m.group().replaceAll("[^0-9]","");
            String suffix=digits.substring(Math.max(0,digits.length()-4));
            m.appendReplacement(out,Matcher.quoteReplacement("••••"+suffix));
        }
        m.appendTail(out);
        return out.toString();
    }
    static String explicitDestination(String body) {
        if(body==null)return null;
        String s=Digits.ascii(body).replace('\u200c',' ').replace('\u064a','\u06cc').replace('\u0643','\u06a9');
        Matcher m=LABEL.matcher(s);
        String result=null;
        while(m.find()){
            String dest=safeDestination(m.group(2));
            if(dest==null)continue;
            // Do not export bare short codes under ambiguous labels.
            if(dest.matches("[0-9]+"))continue;
            if(result!=null&&!result.equals(dest))return null;
            result=dest;
        }
        return result;
    }
    static String sourceTime(String body,String bank,long arrival,long date) {
        // The upstream parser trusts a date/time only when plausible relative to SMS arrival.
        long parsed=MessageDate.eventTime(body,arrival,BankRules.calendar(bank));
        if(parsed!=date||parsed==arrival) return timeAt(arrival,false)+" (دریافت پیامک)";
        Matcher m=CLOCK.matcher(TextNormalizer.normalize(body));
        while(m.find()){
            int h=Integer.parseInt(m.group(1)),min=Integer.parseInt(m.group(2));
            if(h>23||min>59)continue;
            if(m.group(3)!=null){
                int sec=Integer.parseInt(m.group(3));
                if(sec<=59)return String.format(Locale.ROOT,"%02d:%02d:%02d",h,min,sec);
            }
            return String.format(Locale.ROOT,"%02d:%02d",h,min);
        }
        // A date-only bank statement does not establish a clock time. Do not invent midnight.
        return "";
    }
    static Map<String,SheetsDetails> read(Context c,long installed,java.util.function.Predicate<Transaction> wanted) throws Exception {
        Map<String,String> merchants;
        try { merchants=BalanceData.readMerchants(c); } catch(Exception e){merchants=new HashMap<>();}
        final Map<String,String> verified=merchants;
        Map<String,SheetsDetails> result=new HashMap<>();
        Set<String> ambiguous=new HashSet<>();
        SourceStore.forEachLatestTransactionAfterSources(c,256,BalanceData.historyRulesVersion(),
            source->source.arrivalTime>=installed,
            t->t.date>=installed&&t.amount<0&&t.sig!=null&&wanted.test(t),
            (source,t)->{
                String k=BalanceData.noteKey(t);
                String time=sourceTime(source.rawBody,source.bank,source.arrivalTime,t.date);
                String destination=safeDestination(verified.get(k));
                if(destination==null)destination=explicitDestination(source.rawBody);
                SheetsDetails next=new SheetsDetails(time,destination);
                SheetsDetails prior=result.putIfAbsent(k,next);
                if(prior!=null&&(!java.util.Objects.equals(prior.time,time)||!java.util.Objects.equals(prior.destination,destination)))ambiguous.add(k);
            });
        for(String k:ambiguous)result.remove(k);
        // Retain independently verified merchants even when source timing is unavailable.
        for(Map.Entry<String,String> e:verified.entrySet())
            if(!result.containsKey(e.getKey()))result.put(e.getKey(),new SheetsDetails(null,safeDestination(e.getValue())));
        return result;
    }
}
