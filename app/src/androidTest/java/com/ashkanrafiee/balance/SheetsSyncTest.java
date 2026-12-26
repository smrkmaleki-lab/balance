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
        assertEquals(4,row.length());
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
        assertNotEquals(row.getString("id"),SheetsSync.testRow(c.getTimeInMillis()).getString("id"));
    }
    @Test public void onlyGoogleEndpointAccepted() {
        assertTrue(SheetsSync.validEndpoint("https://script.google.com/macros/s/abc_123/exec"));
        assertFalse(SheetsSync.validEndpoint("https://script.google.com.evil.example/macros/s/abc/exec"));
        assertFalse(SheetsSync.validEndpoint("http://script.google.com/macros/s/abc/exec"));
    }
}
