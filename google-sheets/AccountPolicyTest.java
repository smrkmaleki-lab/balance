package com.ashkanrafiee.balance;

import java.util.HashMap;
import java.util.Map;

public final class AccountPolicyTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        Map<String,Long> selected=new HashMap<>();
        check(!SheetsAccountPolicy.allows(selected,"Bank|1234",200,-1000));
        check(!SheetsAccountPolicy.allows(selected,"Bank|5678",200,-1000));
        selected.put("Bank|1234",100L);
        check(SheetsAccountPolicy.allows(selected,"Bank|1234",200,-1000));
        check(!SheetsAccountPolicy.allows(selected,"Bank|5678",200,-1000));
        check(!SheetsAccountPolicy.allows(selected,"Bank",200,-1000));
        check(!SheetsAccountPolicy.allows(selected,"Bank|1234",99,-1000));
        check(!SheetsAccountPolicy.allows(selected,"Bank|1234",200,1000));
        check(!SheetsAccountPolicy.allows(selected,"Bank|1234",200,0));
        // Revoke while an offline batch is pending; the same dispatch policy must reject it.
        selected.remove("Bank|1234");
        check(!SheetsAccountPolicy.allows(selected,"Bank|1234",200,-1000));
        selected.put("Bank|1234",300L);
        check(!SheetsAccountPolicy.allows(selected,"Bank|1234",200,-1000));
        check(SheetsAccountPolicy.allows(selected,"Bank|1234",301,-1000));
        selected.put("Bank",100L);
        check(SheetsAccountPolicy.allows(selected,"Bank",200,-1000));
        check(!SheetsAccountPolicy.allows(selected,"Bank|5678",200,-1000));
        System.out.println("PASS: default off, exact account isolation, withdrawals only, activation cutoff, offline revocation and re-enable");
    }
}
