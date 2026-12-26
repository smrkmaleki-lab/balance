package com.ashkanrafiee.balance;
import org.junit.Test;
import static org.junit.Assert.*;
import org.json.JSONObject;
import java.util.Calendar;
import java.util.TimeZone;

public class SheetsSyncTest {
    @Test public void withdrawalMappingAndCutoff() throws Exception {
        Calendar c=Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"));
        c.clear(); c.set(2026,Calendar.MARCH,21,12,0);
        long date=c.getTimeInMillis();
        byte[] key=new byte[32];
        assertNull(SheetsSync.row(new Transaction("Bank",date,1000,"a"),date,key));
        assertNull(SheetsSync.row(new Transaction("Bank",date-1,-1000,"a"),date,key));
        JSONObject row=SheetsSync.row(new Transaction("Bank",date,-123450,"a"),date,key);
        assertEquals(1,row.getInt("day"));
        assertEquals("فروردین",row.getString("month"));
        assertEquals(12345,row.getDouble("amount"),0);
        assertEquals(5,row.length());
        assertEquals("1405/01/01",row.getString("fullDate"));
        assertEquals(row.getString("id"),SheetsSync.row(new Transaction("Bank",date,-123450,"a"),date,key).getString("id"));
        assertNotEquals(row.getString("id"),SheetsSync.row(new Transaction("Bank",date,-123450,"b"),date,key).getString("id"));
    }
    @Test public void testPayloadIsZeroAndUnique() throws Exception {
        Calendar c=Calendar.getInstance(TimeZone.getTimeZone("Asia/Tehran"));
        c.clear(); c.set(2026,Calendar.MARCH,21,12,0);
        JSONObject row=SheetsSync.testRow(c.getTimeInMillis());
        assertEquals(1,row.getInt("day"));
        assertEquals("فروردین",row.getString("month"));
        assertEquals(0,row.getInt("amount"));
        assertEquals(43,row.getString("id").length());
        assertEquals("1405/01/01",row.getString("fullDate"));
        assertEquals("12:00:00",row.getString("time"));
        assertNotEquals(row.getString("id"),SheetsSync.testRow(c.getTimeInMillis()).getString("id"));
    }
    @Test public void destinationIsExplicitAndMasked() {
        assertEquals("فروشگاه آزمایشی",SheetsDetails.explicitDestination("برداشت ۱۰۰۰\nنام پذیرنده: فروشگاه آزمایشی"));
        assertEquals("••••1234",SheetsDetails.explicitDestination("کارت مقصد: 1111222233331234"));
        assertNull(SheetsDetails.explicitDestination("شماره کارت: 1111222233331234"));
        assertNull(SheetsDetails.safeDestination("رمز یکبار مصرف 123456"));
    }
    @Test public void updaterUsesOnlyTrustedHttpsHosts() throws Exception {
        assertTrue(SheetsUpdateActivity.allowed(new java.net.URL("https://github.com/smrkmaleki-lab/balance")));
        assertTrue(SheetsUpdateActivity.allowed(new java.net.URL("https://release-assets.githubusercontent.com/file")));
        assertTrue(SheetsUpdateActivity.allowed(new java.net.URL("https://raw.githubusercontent.com/file")));
        assertFalse(SheetsUpdateActivity.allowed(new java.net.URL("https://github.com.evil.example/file")));
        assertFalse(SheetsUpdateActivity.allowed(new java.net.URL("http://github.com/file")));
        assertFalse(SheetsUpdateActivity.allowed(new java.net.URL("https://github.com:444/file")));
        String tag="sheets-123456abcdef";
        String url="https://github.com/smrkmaleki-lab/balance/releases/download/"+tag+"/Balance-Sheets.apk";
        JSONObject rel=new JSONObject().put("assets",new org.json.JSONArray().put(new JSONObject().put("name","Balance-Sheets.apk").put("browser_download_url",url)));
        assertEquals(url,SheetsUpdateActivity.asset(rel,tag,"Balance-Sheets.apk"));
        try { SheetsUpdateActivity.asset(rel,tag,"update.json"); fail("missing manifest accepted"); }
        catch(java.io.IOException expected) {}
    }
    @Test public void accountSyncIsOffByDefaultAndNotBankWide() {
        java.util.Map<String,Long> selected=new java.util.HashMap<>();
        Transaction a=new Transaction("Bank","1234",200,-1000,"a");
        Transaction b=new Transaction("Bank","5678",200,-1000,"b");
        Transaction unknown=new Transaction("Bank",null,200,-1000,"c");
        assertFalse(SheetsSelection.allows(selected,a));
        selected.put(BalanceData.storageKey("Bank","1234"),100L);
        assertTrue(SheetsSelection.allows(selected,a));
        assertFalse(SheetsSelection.allows(selected,b));
        assertFalse(SheetsSelection.allows(selected,unknown));
        assertFalse(SheetsSelection.allows(selected,new Transaction("Bank","1234",99,-1000,"d")));
        assertFalse(SheetsSelection.allows(selected,new Transaction("Bank","1234",200,1000,"e")));
        selected.remove(BalanceData.storageKey("Bank","1234"));
        assertFalse(SheetsSelection.allows(selected,a));
        selected.put(BalanceData.storageKey("Bank","1234"),300L);
        assertFalse(SheetsSelection.allows(selected,a));
        assertTrue(SheetsSelection.allows(selected,new Transaction("Bank","1234",301,-1000,"f")));
        selected.put("Bank",100L);
        assertTrue(SheetsSelection.allows(selected,unknown));
        assertFalse(SheetsSelection.allows(selected,b));
    }
    @Test public void onlyGoogleEndpointAccepted() {
        assertTrue(SheetsSync.validEndpoint("https://script.google.com/macros/s/abc_123/exec"));
        assertFalse(SheetsSync.validEndpoint("https://script.google.com.evil.example/macros/s/abc/exec"));
        assertFalse(SheetsSync.validEndpoint("http://script.google.com/macros/s/abc/exec"));
    }
}
