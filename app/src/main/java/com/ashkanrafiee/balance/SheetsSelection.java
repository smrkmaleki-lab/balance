package com.ashkanrafiee.balance;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** Private, explicit per-account opt-in. No existing settings or sent IDs are migrated to an opt-in. */
final class SheetsSelection {
    private static final String PREFS="sheets_sync";
    private static final String FIELD="selection_v1";
    private SheetsSelection(){}
    private static SharedPreferences prefs(Context c){
        return c.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
    }
    static synchronized Map<String,Long> read(Context c)throws Exception{
        String sealed=prefs(c).getString(FIELD,"");
        Map<String,Long> selected=new HashMap<>();
        if(sealed.isEmpty())return selected;
        JSONObject obj=new JSONObject(BalanceData.decryptStorePayload(sealed));
        for(Iterator<String> it=obj.keys();it.hasNext();){
            String key=it.next();
            long since=obj.getLong(key);
            if(key.isEmpty()||since<=0)throw new IllegalStateException("Invalid selection");
            selected.put(key,since);
        }
        return selected;
    }
    static boolean selected(Context c,String key){
        try{return read(c).containsKey(key);}
        catch(Exception e){return false;} // A damaged or unavailable key fails closed.
    }
    static synchronized boolean set(Context c,String key,boolean checked)throws Exception{
        if(key==null||key.isEmpty())throw new IllegalArgumentException();
        Map<String,Long> selected=read(c);
        if(checked){
            if(selected.containsKey(key))return true;
            selected.put(key,System.currentTimeMillis());
        }else selected.remove(key);
        JSONObject obj=new JSONObject();
        for(Map.Entry<String,Long> e:selected.entrySet())obj.put(e.getKey(),e.getValue());
        return prefs(c).edit().putString(FIELD,BalanceData.encryptStorePayload(obj.toString())).commit();
    }
    static boolean allows(Map<String,Long> selected,Transaction t){
        if(t==null)return false;
        // A bank-only card is not a wildcard for any numbered account.
        return SheetsAccountPolicy.allows(selected,BalanceData.storageKey(t.bank,t.account),t.date,t.amount);
    }
}
