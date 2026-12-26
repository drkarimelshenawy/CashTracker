package com.cashtracker.app;

import java.util.*;
import java.util.regex.Pattern;

/** Quantities are stored as integer quarters. No floating-point arithmetic or decimal input. */
public final class DailySalesPolicy {
    private DailySalesPolicy() {}
    public static final int MAX_QUARTERS = 39996;
    public enum Unit {
        PALLET("بالتة"), BOX("علبة"), SACK("شيكارة");
        public final String label;
        Unit(String label) { this.label = label; }
    }
    public enum Category {
        PULSES("بقوليات", Unit.PALLET, 1),
        SPICES("توابل", Unit.BOX, 1),
        RICE("أرز", Unit.PALLET, 4),
        FLOUR_SUGAR("دقيق وسكر", Unit.PALLET, 4),
        LARGE_SACKS("عبوات كبيرة", Unit.SACK, 4);
        public final String label;
        public final Unit unit;
        public final int increment;
        Category(String label, Unit unit, int increment) {
            this.label = label; this.unit = unit; this.increment = increment;
        }
    }
    public static final class Product {
        public final String id, name, brand, printGroup, caseConfiguration;
        public final Category category;
        public Product(String id, String name, String brand, Category category, String printGroup, String caseConfiguration) {
            if (id == null || !id.matches("[A-Za-z0-9-]{1,80}")) throw new IllegalArgumentException("id");
            if (name == null || name.trim().isEmpty() || name.length() > 160) throw new IllegalArgumentException("name");
            if (brand == null || brand.length() > 60 || printGroup == null || printGroup.length() > 100 ||
                caseConfiguration == null || caseConfiguration.length() > 80) throw new IllegalArgumentException("metadata");
            this.id=id; this.name=name.trim(); this.brand=brand.trim(); this.category=Objects.requireNonNull(category);
            this.printGroup=printGroup.trim(); this.caseConfiguration=caseConfiguration.trim();
        }
        public Unit unit() { return category.unit; }
        public boolean allowsFractions() { return category.increment == 1; }
    }
    /** The supplied company's printed ordering is immutable; never renumber after filtering/deletion. */
    public static Integer companyNumber(String id) {
        if(id==null||!id.matches("company-[0-9]{3}"))return null;
        int n=Integer.parseInt(id.substring(8));
        return n>=1&&n<=86?n:null;
    }
    public static Integer parseProductNumber(String text) {
        if(text==null)return null;
        text=text.trim();
        if(text.isEmpty()||text.length()>10)return null;
        long n=0;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);int d;
            if(c>='0'&&c<='9')d=c-'0';
            else if(c>='٠'&&c<='٩')d=c-'٠';
            else if(c>='۰'&&c<='۹')d=c-'۰';
            else return null;
            n=n*10+d;
            if(n>Integer.MAX_VALUE)return null;
        }
        return n>0?(int)n:null;
    }
    public static boolean valid(Category category,int quarters) {
        return category != null && quarters >= 0 && quarters <= MAX_QUARTERS && quarters % category.increment == 0;
    }
    public static int quantity(Category category,int whole,int fractionQuarters) {
        if(whole<0 || whole>9999 || fractionQuarters<0 || fractionQuarters>3) throw new IllegalArgumentException("quantity");
        int q = whole*4 + fractionQuarters;
        if(!valid(category,q)) throw new IllegalArgumentException("quantity");
        return q;
    }
    public static int whole(int q) { return q/4; }
    public static int fraction(int q) { return q%4; }
    public static int changeWhole(Category category,int q,int delta) {
        if(!valid(category,q) || (delta!=1 && delta!=-1)) throw new IllegalArgumentException("quantity");
        return quantity(category,whole(q)+delta,fraction(q));
    }
    /** Inputs deliberately reject dots, decimal separators, spaces, signs and letters. */
    public static Integer parseWhole(String text) {
        if(text==null || text.length()<1 || text.length()>4) return null;
        int n=0;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);int d;
            if(c>='0'&&c<='9')d=c-'0';
            else if(c>='٠'&&c<='٩')d=c-'٠';
            else if(c>='۰'&&c<='۹')d=c-'۰';
            else return null;
            n=n*10+d;
        }
        return n;
    }
    public static String decimal(int q) {
        if(q<0 || q>MAX_QUARTERS) throw new IllegalArgumentException("quantity");
        return whole(q)+new String[]{"",".25",".5",".75"}[fraction(q)];
    }
    public static String spoken(Product product,int q) {
        if(!valid(product.category,q)) throw new IllegalArgumentException("quantity");
        int n=whole(q);int f=fraction(q);
        if(f==0)return n+" "+product.unit().label;
        String prefix=new String[]{"","ربع","نصف","ثلاثة أرباع"}[f];
        return (n==0?"":n+" و")+prefix+" "+product.unit().label;
    }
}
