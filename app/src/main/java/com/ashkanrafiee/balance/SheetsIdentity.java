package com.ashkanrafiee.balance;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Calendar;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Additional cross-device evidence; never replaces the existing per-install retry ID. */
final class SheetsIdentity {
    private SheetsIdentity() {}
    private static String hmac(byte[] key,String data) throws Exception {
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key,"HmacSHA256"));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
    }
    static String device(byte[] localKey) throws Exception {
        return hmac(localKey,"balance-sheets-device-v2");
    }
    private static String field(String s) { return s==null?"-":s.length()+":"+s; }
    static String shared(String token,Transaction t,String clock) throws Exception {
        // Clockless, manual, legacy, or ambiguous sources must remain separate.
        if(t.sig==null || t.content==null || !t.content.matches("[0-9a-f]{32}") ||
           t.account==null || t.account.isEmpty() || t.amount>=0 ||
           clock==null || !clock.matches("(?:[01][0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?")) return null;
        String[] parts=t.sig.split(":",-1);
        if(parts.length!=5 || !"e2".equals(parts[0]) || !"d".equals(parts[2])) return null;
        // Need an explicit reference or the resulting balance, in addition to the stated
        // date/clock and complete source digest. Never match merely on amount or minute.
        if(parts[3].isEmpty() && t.balance==null) return null;
        // MessageDate interprets the bank's stated calendar in the device timezone.
        // Recover those wall-date components rather than hashing differing epoch offsets.
        Calendar local=Calendar.getInstance();
        local.setTimeInMillis(t.date);
        String date=String.format(Locale.ROOT,"%04d-%02d-%02d",local.get(Calendar.YEAR),
            local.get(Calendar.MONTH)+1,local.get(Calendar.DAY_OF_MONTH));
        String material=field(t.bank)+field(t.account)+field(date)+field(clock)+field(parts[3])
            +field(t.content)+field(Long.toString(t.amount))+field(t.balance==null?null:t.balance.toString());
        return hmac(token.getBytes(StandardCharsets.UTF_8),"balance-sheets-cross-device-v2|"+material);
    }
}
