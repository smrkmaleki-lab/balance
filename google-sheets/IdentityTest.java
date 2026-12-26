package com.ashkanrafiee.balance;
import java.util.Calendar;
import java.util.Objects;
import java.util.TimeZone;

public final class IdentityTest {
    private static final String TOKEN="a".repeat(64), HASH="a".repeat(32);
    static void check(boolean b){if(!b)throw new AssertionError();}
    static long event(){
        Calendar c=Calendar.getInstance();c.clear();c.set(2026,11,26,10,5);return c.getTimeInMillis();
    }
    static Transaction t(String account,long date,long amount,Long balance,String marker,String ref,String content){
        return new Transaction("ExampleBank",account,date,amount,balance,"e2:base:"+marker+":"+ref+":"+date,content);
    }
    static String id(Transaction t,String clock)throws Exception{return SheetsIdentity.shared(TOKEN,t,clock);}
    public static void main(String[] args)throws Exception{
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tehran"));
        long a=event();
        Transaction initial=t("1234",a,-500000,600000L,"d","",HASH);
        String id=id(initial,"10:05");
        check(id!=null && id.length()==43);
        check(id.equals(id(t("1234",a,-500000,600000L,"d","",HASH),"10:05")));
        check(!id.equals(id(t("1234",a,-500000,100000L,"d","","b".repeat(32)),"10:05")));
        check(!id.equals(id(t("2345",a,-500000,600000L,"d","",HASH),"10:05")));
        check(!id.equals(id(t("1234",a+60000,-500000,600000L,"d","",HASH),"10:06")));
        check(!id.equals(id(t("1234",a,-500000,600000L,"d","982321",HASH),"10:05")));
        check(!id.equals(id(t("1234",a,-500000,600000L,"d","","c".repeat(32)),"10:05")));
        check(id(t("1234",a,-500000,600000L,"a","",HASH),"10:05")==null);
        check(id(initial,"10:05 (دریافت پیامک)")==null);
        check(id(initial,null)==null);
        check(id(t("1234",a,-500000,null,"d","",HASH),"10:05")==null);
        check(id(t("1234",a,-500000,null,"d","123456789",HASH),"10:05")!=null);
        check(id(t(null,a,-500000,600000L,"d","",HASH),"10:05")==null);
        check(id(t("1234",a,-500000,600000L,"d","",null),"10:05")==null);
        check(!id.equals(SheetsIdentity.shared("b".repeat(64),initial,"10:05")));
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Brussels"));
        check(id.equals(id(t("1234",event(),-500000,600000L,"d","",HASH),"10:05")));
        byte[] key1=new byte[32], key2=new byte[32];key2[0]=1;
        check(!SheetsIdentity.device(key1).equals(SheetsIdentity.device(key2)));
        check(SheetsIdentity.device(key1).equals(SheetsIdentity.device(key1)));
        System.out.println("PASS: cross-device identity, distinct same-amount payments, timezone, missing evidence, key separation");
    }
}
