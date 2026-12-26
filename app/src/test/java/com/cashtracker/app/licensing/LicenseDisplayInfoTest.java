package com.cashtracker.app.licensing;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.Map;

public final class LicenseDisplayInfoTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("display check "+checks);checks++;}
    static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    static byte[] derToRaw(byte[] der){
        byte[] raw=new byte[64];int p=2;
        for(int i=0;i<2;i++){
            if(der[p++]!=2)throw new AssertionError("DER integer");
            int n=der[p++]&255;int offset=n==33?1:0;
            if(n-offset>32)throw new AssertionError("DER size");
            System.arraycopy(der,p+offset,raw,i*32+32-(n-offset),n-offset);p+=n;
        }return raw;
    }
    @org.junit.Test public void verifiedDisplayOnly()throws Exception{main(new String[0]);}
    public static void main(String[]args)throws Exception{
        checks=0;
        long issued=1800000000000L,offline=issued+60000L,expiry=issued+86400000L;
        String uid="uid",device="a".repeat(64),challenge="C".repeat(32);
        LeaseGate.Claims claims=new LeaseGate.Claims(1,"cashtracker",uid,device,"L".repeat(32),challenge,"trial",11,issued,offline,expiry,1);
        LeaseGate.Parser parser=new LeaseGate.Parser(){
            public LeaseGate.Header header(String value){return new LeaseGate.Header("ES256","APPCORE-LEASE","test");}
            public LeaseGate.Claims claims(String value){return claims;}
        };
        var gen=KeyPairGenerator.getInstance("EC");gen.initialize(new ECGenParameterSpec("secp256r1"));var keys=gen.generateKeyPair();
        String input=b64("{}".getBytes(StandardCharsets.UTF_8))+"."+b64("{\"test\":true}".getBytes(StandardCharsets.UTF_8));
        Signature sig=Signature.getInstance("SHA256withECDSA");sig.initSign(keys.getPrivate());sig.update(input.getBytes(StandardCharsets.US_ASCII));
        String token=input+"."+b64(derToRaw(sig.sign()));
        LeaseGate gate=new LeaseGate(Map.of("test",keys.getPublic()),parser);
        LeaseGate.Binding binding=new LeaseGate.Binding("cashtracker",uid,device,11);
        LeaseGate.Anchor anchor=gate.acceptFresh(token,challenge,binding,new LeaseGate.Clock(1,100),new LeaseGate.Clock(1,200));
        LeaseGate.DisplayInfo info=gate.displayInfo(anchor,binding,new LeaseGate.Clock(1,1100));
        check(info!=null);check(info.issuedAt==issued);check(info.licenseExpiresAt==expiry);check(info.offlineUntil==offline);
        check(info.estimatedServerTime==issued+1000);check(info.remainingMillis()==expiry-issued-1000);check("trial".equals(info.tier));
        check(gate.displayInfo(anchor,new LeaseGate.Binding("cashtracker","other",device,11),new LeaseGate.Clock(1,1100))==null);
        check(gate.displayInfo(anchor,new LeaseGate.Binding("cashtracker",uid,"b".repeat(64),11),new LeaseGate.Clock(1,1100))==null);
        check(gate.displayInfo(anchor,new LeaseGate.Binding("cashtracker",uid,device,12),new LeaseGate.Clock(1,1100))==null);
        check(gate.displayInfo(anchor,binding,new LeaseGate.Clock(2,1100))==null);
        check(gate.displayInfo(anchor,binding,new LeaseGate.Clock(1,60100))==null);
        check(gate.displayInfo(anchor,binding,new LeaseGate.Clock(1,99))==null);
        check(gate.displayInfo(new LeaseGate.Anchor(input+"."+b64(new byte[64]),1,100),binding,new LeaseGate.Clock(1,200))==null);
        check(gate.check(anchor,binding,new LeaseGate.Clock(1,1100))==LeaseGate.Status.ACTIVE);
        System.out.println("PASS "+checks+" license display checks");
    }
}
