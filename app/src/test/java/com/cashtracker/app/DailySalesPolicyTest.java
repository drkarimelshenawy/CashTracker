package com.cashtracker.app;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class DailySalesPolicyTest {
    @Test public void catalogAndUnitRules() {
        var catalog = DailySalesCatalog.companyTemplate();
        assertEquals(86,catalog.size());
        assertEquals(86,catalog.stream().map(p->p.id).distinct().count());
        assertEquals(15,catalog.stream().filter(p->p.category==DailySalesPolicy.Category.LARGE_SACKS).count());
        assertTrue(catalog.stream().allMatch(p->p.caseConfiguration.isEmpty()));
        for(var product:catalog)
            for(int fraction=0;fraction<4;fraction++)
                assertEquals(product.allowsFractions()||fraction==0,DailySalesPolicy.valid(product.category,8+fraction));
    }
    @Test public void immutableNumbersAndArabicLookup(){
        var products=DailySalesCatalog.companyTemplate();
        for(int i=0;i<products.size();i++)assertEquals(Integer.valueOf(i+1),DailySalesPolicy.companyNumber(products.get(i).id));
        assertEquals(Integer.valueOf(73),DailySalesPolicy.parseProductNumber("٧٣"));
        assertEquals(Integer.valueOf(73),DailySalesPolicy.parseProductNumber("۰۷۳"));
        assertEquals(Integer.valueOf(73),DailySalesPolicy.parseProductNumber("073"));
        for(String bad:Arrays.asList("5.0","-1","0","صنف 1","2147483648",""))assertNull(bad,DailySalesPolicy.parseProductNumber(bad));
    }
    @Test public void exactQuartersAndDigitOnlyInput() {
        var product=DailySalesCatalog.companyTemplate().get(0);
        assertEquals(2,DailySalesPolicy.quantity(product.category,0,2));
        assertEquals("0.5",DailySalesPolicy.decimal(2));
        assertEquals("نصف بالتة",DailySalesPolicy.spoken(product,2));
        assertEquals("2.5",DailySalesPolicy.decimal(DailySalesPolicy.quantity(product.category,2,2)));
        assertEquals("0.75",DailySalesPolicy.decimal(3));
        assertEquals(Integer.valueOf(5),DailySalesPolicy.parseWhole("٥"));
        assertEquals(Integer.valueOf(5),DailySalesPolicy.parseWhole("۵"));
        for(String s:Arrays.asList("5.0","0.5","٥٫٠","-1","١٠٠٠٠"," 1",""))
            assertNull(s,DailySalesPolicy.parseWhole(s));
    }
}
