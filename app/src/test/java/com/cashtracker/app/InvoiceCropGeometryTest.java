package com.cashtracker.app;
import org.junit.Test;
import static org.junit.Assert.*;

public class InvoiceCropGeometryTest {
    @Test public void fullAndRectangularCorner() {
        float[] full=InvoiceCropGeometry.full();
        assertTrue(InvoiceCropGeometry.valid(full));
        float[] moved=InvoiceCropGeometry.move(full,0,.2f,.3f,false);
        assertArrayEquals(new float[]{.2f,.3f,1,.3f,1,1,.2f,1},moved,0.00001f);
        assertArrayEquals(full,InvoiceCropGeometry.full(),0);
        assertArrayEquals(new int[]{800,1400},InvoiceCropGeometry.outputSize(moved,1000,2000,3000));
    }
    @Test public void perspectiveAndInvalidBoundary() {
        float[] p=InvoiceCropGeometry.move(InvoiceCropGeometry.full(),0,.2f,.15f,true);
        assertTrue(InvoiceCropGeometry.valid(p));
        assertEquals(1f,p[2],0);assertEquals(0f,p[3],0);
        assertSame(p,InvoiceCropGeometry.move(p,0,1,1,true));
        assertSame(p,InvoiceCropGeometry.move(p,0,Float.NaN,0,true));
        assertFalse(InvoiceCropGeometry.valid(new float[]{0,0,1,1,1,0,0,1}));
    }
    @Test public void rotationAndBoundingRectangle() {
        float[] p=InvoiceCropGeometry.move(InvoiceCropGeometry.full(),0,.2f,.3f,true);
        float[] r=InvoiceCropGeometry.rotateClockwise(p);
        assertEquals(.7f,r[2],.00001f);assertEquals(.2f,r[3],.00001f);
        for(int i=0;i<3;i++)r=InvoiceCropGeometry.rotateClockwise(r);
        assertArrayEquals(p,r,.00001f);
        assertArrayEquals(InvoiceCropGeometry.full(),InvoiceCropGeometry.rectangle(p),0);
    }
    @Test public void boundedOutputAndNoUpscaling() {
        assertArrayEquals(new int[]{100,200},InvoiceCropGeometry.outputSize(InvoiceCropGeometry.full(),100,200,3000));
        assertArrayEquals(new int[]{1500,3000},InvoiceCropGeometry.outputSize(InvoiceCropGeometry.full(),5000,10000,3000));
        int[] square=InvoiceCropGeometry.outputSize(InvoiceCropGeometry.full(),9000,9000,3000);
        assertTrue((long)square[0]*square[1]<=5_010_000);
        assertEquals(square[0],square[1]);
    }
}
