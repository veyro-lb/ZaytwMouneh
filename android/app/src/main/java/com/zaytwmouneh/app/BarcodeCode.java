package com.zaytwmouneh.app;

/** Exact numeric POS barcode normalization. No URL or untrusted payload execution. */
final class BarcodeCode {
    private BarcodeCode(){}
    static String normalize(String input){
        if(input==null||input.length()>80)return "";
        StringBuilder digits=new StringBuilder();
        for(int i=0;i<input.length();i++){
            char ch=input.charAt(i);
            if(Character.isWhitespace(ch)||ch=='-')continue;
            int digit=Character.digit(ch,10);
            if(digit<0)return "";
            digits.append((char)('0'+digit));
        }
        return digits.length()>=8&&digits.length()<=18?digits.toString():"";
    }
}
