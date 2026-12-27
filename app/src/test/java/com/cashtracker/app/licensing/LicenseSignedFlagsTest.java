package com.cashtracker.app.licensing;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.nio.charset.StandardCharsets;
import java.util.Map;

public final class LicenseSignedFlagsTest {
    static final long I=1800000000000L, O=I+60000L,D=I+7*86400000L;
    static final String UID="user",DEVICE="a".repeat(64),CH="c".repeat(32);
    static int n;
    static void check(boolean v){if(!v)throw new AssertionError("signed flag check "+n);n++;}
    static String signed(KeyPair key,String kind)throws Exception{
        String input=LicenseDisplayInfoTest.b64("{}".getBytes(StandardCharsets.UTF_8))+"."+LicenseDisplayInfoTest.b64(kind.getBytes(StandardCharsets.UTF_8));
        Signature s=Signature.getInstance("SHA256withECDSA");s.initSign(key.getPrivate());s.update(input.getBytes(StandardCharsets.US_ASCII));
        return input+"."+LicenseDisplayInfoTest.b64(LicenseDisplayInfoTest.derToRaw(s.sign()));
    }
    @org.junit.Test public void flagsRequireVerifiedLease()throws Exception{main(new String[0]);}
    public static void main(String[] args)throws Exception{
        n=0;
        var g=KeyPairGenerator.getInstance("EC");g.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair key=g.generateKeyPair();
        LeaseGate.Parser parser=new LeaseGate.Parser(){
            public LeaseGate.Header header(String json){return new LeaseGate.Header("ES256","APPCORE-LEASE","test");}
            public LeaseGate.Claims claims(String json){
                boolean permanent=json.equals("permanent")||json.equals("bad-permanent");
                boolean automatic=json.equals("automatic")||json.equals("bad-automatic");
                String tier=json.equals("automatic")||json.equals("manual-trial")||json.equals("bad-permanent")?"trial":"full";
                long expiry=permanent?LeaseGate.PERMANENT_COMPAT_EXPIRY:D;
                return new LeaseGate.Claims(1,"cashtracker",UID,DEVICE,"l".repeat(32),CH,tier,13,I,O,expiry,1,permanent,automatic);
            }
        };
        LeaseGate gate=new LeaseGate(Map.of("test",key.getPublic()),parser);
        LeaseGate.Binding binding=new LeaseGate.Binding("cashtracker",UID,DEVICE,13);
        LeaseGate.Clock start=new LeaseGate.Clock(1,1),now=new LeaseGate.Clock(1,10);
        for(String kind:new String[]{"automatic","manual-trial","manual-full","permanent"}){
            String token=signed(key,kind);
            LeaseGate.Anchor anchor=gate.acceptFresh(token,CH,binding,start,now);
            var info=gate.displayInfo(anchor,binding,now);
            check(info!=null);check(info.automaticTrial==kind.equals("automatic"));check(info.permanent==kind.equals("permanent"));
            check(gate.check(anchor,binding,new LeaseGate.Clock(1,60001))==LeaseGate.Status.EXPIRED);
            check(gate.displayInfo(anchor,binding,new LeaseGate.Clock(2,10))==null);
            check(gate.displayInfo(anchor,new LeaseGate.Binding("cashtracker","other",DEVICE,13),now)==null);
        }
        for(String kind:new String[]{"bad-automatic","bad-permanent"}){
            boolean denied=false;try{gate.acceptFresh(signed(key,kind),CH,binding,start,now);}catch(IllegalArgumentException e){denied=true;}check(denied);
        }
        String[] t=signed(key,"manual-full").split("\\.");
        String tampered=t[0]+"."+LicenseDisplayInfoTest.b64("automatic".getBytes(StandardCharsets.UTF_8))+"."+t[2];
        boolean denied=false;try{gate.acceptFresh(tampered,CH,binding,start,now);}catch(IllegalArgumentException e){denied=true;}check(denied);
        System.out.println("PASS "+n+" signed auto-trial/permanent flags checks");
    }
}
