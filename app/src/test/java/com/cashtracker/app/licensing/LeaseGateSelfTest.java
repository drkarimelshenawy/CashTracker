package com.cashtracker.app.licensing;
import java.security.*;
import java.security.spec.ECGenParameterSpec;
import java.nio.charset.StandardCharsets;
import java.util.*;
public class LeaseGateSelfTest {
 static String b64(byte[] b){return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
 static String b64(String s){return b64(s.getBytes(StandardCharsets.UTF_8));}
 static void check(boolean v,String label){if(!v)throw new AssertionError(label);System.out.println("PASS "+label);}
 public static void main(String[] args)throws Exception{
  var gen=KeyPairGenerator.getInstance("EC");gen.initialize(new ECGenParameterSpec("secp256r1"));var pair=gen.generateKeyPair();
  String challenge="A".repeat(32),uid="uid",device="a".repeat(64),license="B".repeat(32);
  var claims=new LeaseGate.Claims(1,"cashtracker",uid,device,license,challenge,"trial",10,1000000,1060000,2000000,1);
  var parser=new LeaseGate.Parser(){
   public LeaseGate.Header header(String j){return new LeaseGate.Header("ES256","APPCORE-LEASE","k1");}
   public LeaseGate.Claims claims(String j){return claims;}
  };
  var gate=new LeaseGate(Map.of("k1",pair.getPublic()),parser);
  var binding=new LeaseGate.Binding("cashtracker",uid,device,10);
  String body=b64("header")+"."+b64("claims");
  var sig=Signature.getInstance("SHA256withECDSAinP1363Format");sig.initSign(pair.getPrivate());sig.update(body.getBytes(StandardCharsets.US_ASCII));
  String token=body+"."+b64(sig.sign());
  var anchor=gate.acceptFresh(token,challenge,binding,new LeaseGate.Clock(3,100),new LeaseGate.Clock(3,500));
  check(gate.check(anchor,binding,new LeaseGate.Clock(3,59999))==LeaseGate.Status.ACTIVE,"valid signed lease");
  check(gate.check(anchor,binding,new LeaseGate.Clock(3,60100))==LeaseGate.Status.EXPIRED,"expired offline lease");
  check(gate.check(anchor,binding,new LeaseGate.Clock(4,500))==LeaseGate.Status.RECHECK_REQUIRED,"reboot invalidates anchor");
  check(gate.check(anchor,binding,new LeaseGate.Clock(-1,500))==LeaseGate.Status.RECHECK_REQUIRED,"unknown boot invalidates anchor");
  check(gate.check(anchor,binding,new LeaseGate.Clock(3,50))==LeaseGate.Status.RECHECK_REQUIRED,"monotonic rollback denied");
  check(gate.check(anchor,new LeaseGate.Binding("cashtracker","other",device,10),new LeaseGate.Clock(3,500))==LeaseGate.Status.RECHECK_REQUIRED,"wrong account");
  check(gate.check(anchor,new LeaseGate.Binding("cashtracker",uid,"b".repeat(64),10),new LeaseGate.Clock(3,500))==LeaseGate.Status.RECHECK_REQUIRED,"wrong device");
  check(gate.check(anchor,new LeaseGate.Binding("cashtracker",uid,device,11),new LeaseGate.Clock(3,500))==LeaseGate.Status.RECHECK_REQUIRED,"app version changed");
  check(gate.check(new LeaseGate.Anchor(token.replace(b64("claims"),b64("tampered")),3,100),binding,new LeaseGate.Clock(3,500))==LeaseGate.Status.RECHECK_REQUIRED,"tampered payload");
  boolean rejected=false;try{gate.acceptFresh(token,"C".repeat(32),binding,new LeaseGate.Clock(3,100),new LeaseGate.Clock(3,500));}catch(Exception e){rejected=true;}check(rejected,"old network response cannot re-anchor against new challenge");
  rejected=false;try{gate.acceptFresh(token,challenge,binding,new LeaseGate.Clock(3,100),new LeaseGate.Clock(3,60100));}catch(Exception e){rejected=true;}check(rejected,"network delay consumes lease duration");
 }
}
