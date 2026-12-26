package com.zaytwmouneh.app;
public final class BarcodeCodeTest {
    private static void check(String input,String expected){
        if(!expected.equals(BarcodeCode.normalize(input)))throw new AssertionError("Unexpected barcode normalization: "+input);
    }
    public static void main(String[] args){
        check("52111004836497","52111004836497");
        check("٠٠١٢٣٤٥٦٧٨","0012345678");
        check(" 5211-1004 836497 ","52111004836497");
        check("https://example.com/52111004836497","");
        check("1234567","");
        check("1234567890123456789","");
        check(null,"");
        System.out.println("PASS: exact numeric barcode parsing, leading zeros, localized digits and invalid inputs");
    }
}
