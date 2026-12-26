package com.ashkanrafiee.balance;

import java.util.Map;

/** Pure, exact-match policy used both during staging and immediately before dispatch. */
final class SheetsAccountPolicy {
    private SheetsAccountPolicy(){}
    static boolean allows(Map<String,Long> selected,String accountKey,long date,long amount){
        if(accountKey==null||amount>=0)return false;
        Long since=selected.get(accountKey);
        return since!=null&&since>0&&date>=since;
    }
}
