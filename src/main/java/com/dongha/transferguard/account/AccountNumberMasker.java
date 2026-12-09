package com.dongha.transferguard.account;

public final class AccountNumberMasker {

    private AccountNumberMasker() {
    }

    public static String mask(String accountNumber) {
        int start = accountNumber.indexOf('-') + 1;
        int end = accountNumber.length() - 4;
        StringBuilder masked = new StringBuilder(accountNumber);
        for (int i = start; i < end; i++) {
            if (Character.isDigit(masked.charAt(i))) {
                masked.setCharAt(i, '*');
            }
        }
        return masked.toString();
    }
}