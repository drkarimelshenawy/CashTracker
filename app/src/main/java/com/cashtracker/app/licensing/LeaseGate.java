package com.cashtracker.app.licensing;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Signature;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;

/** Pure JVM gate. Never establishes a fresh monotonic anchor from a cached token. */
public final class LeaseGate {
    public static final long PERMANENT_COMPAT_EXPIRY=253402300799000L;
    private static final long MAX_OFFLINE = 30L * 24 * 60 * 60 * 1000;
    private final Map<String,PublicKey> trusted;
    private final Parser parser;
    public interface Parser {
        Header header(String json) throws Exception;
        Claims claims(String json) throws Exception;
    }
    public static final class Header {
        public final String alg, type, kid;
        public Header(String alg,String type,String kid){this.alg=alg;this.type=type;this.kid=kid;}
    }
    public static final class Claims {
        public final long schema, version, issuedAt, expiresAt, licenseExpiresAt, revision;
        public final String app, uid, deviceId, licenseId, challengeId, tier;
        public final boolean permanent, automaticTrial;
        public Claims(long schema,String app,String uid,String deviceId,String licenseId,String challengeId,String tier,long version,long issuedAt,long expiresAt,long licenseExpiresAt,long revision){
            this(schema,app,uid,deviceId,licenseId,challengeId,tier,version,issuedAt,expiresAt,licenseExpiresAt,revision,false,false);
        }
        public Claims(long schema,String app,String uid,String deviceId,String licenseId,String challengeId,String tier,long version,long issuedAt,long expiresAt,long licenseExpiresAt,long revision,boolean permanent,boolean automaticTrial){
            this.permanent=permanent;this.automaticTrial=automaticTrial;
            this.schema=schema;this.app=app;this.uid=uid;this.deviceId=deviceId;this.licenseId=licenseId;this.challengeId=challengeId;this.tier=tier;
            this.version=version;this.issuedAt=issuedAt;this.expiresAt=expiresAt;this.licenseExpiresAt=licenseExpiresAt;this.revision=revision;
        }
    }
    public static final class Binding {
        public final String app,uid,deviceId;
        public final long version;
        public Binding(String app,String uid,String deviceId,long version){this.app=app;this.uid=uid;this.deviceId=deviceId;this.version=version;}
    }
    public static final class Clock {
        public final long boot, elapsed;
        public Clock(long boot,long elapsed){this.boot=boot;this.elapsed=elapsed;}
    }
    public static final class Anchor {
        public final String token;
        public final long boot, requestElapsed;
        // Only a validated network response or an integrity-checked local store may instantiate this.
        Anchor(String token,long boot,long requestElapsed){this.token=token;this.boot=boot;this.requestElapsed=requestElapsed;}
    }
    public enum Status { ACTIVE, EXPIRED, RECHECK_REQUIRED }
    public LeaseGate(Map<String,PublicKey> trusted,Parser parser){this.trusted=java.util.Collections.unmodifiableMap(new java.util.HashMap<>(trusted));this.parser=parser;}
    private static boolean valid(String v,String pattern){return v!=null&&v.matches(pattern);}
    private static byte[] decode(String v){
        if(!valid(v,"[A-Za-z0-9_-]+"))throw new IllegalArgumentException("encoding");
        return Base64.getUrlDecoder().decode(v);
    }
    private Claims verify(String token,Binding binding)throws Exception{
        if(token==null||token.length()>16384||binding==null||!valid(binding.deviceId,"[a-f0-9]{64}")||binding.uid==null||binding.uid.isEmpty())throw new IllegalArgumentException("binding");
        String[] p=token.split("\\.",-1);if(p.length!=3)throw new IllegalArgumentException("token");
        Header h=parser.header(new String(decode(p[0]),StandardCharsets.UTF_8));
        if(!"ES256".equals(h.alg)||!"APPCORE-LEASE".equals(h.type)||!valid(h.kid,"[A-Za-z0-9_-]{1,64}"))throw new IllegalArgumentException("header");
        PublicKey k=trusted.get(h.kid);if(k==null)throw new IllegalArgumentException("unknown key");
        Signature sig=Signature.getInstance("SHA256withECDSA");sig.initVerify(k);sig.update((p[0]+"."+p[1]).getBytes(StandardCharsets.US_ASCII));
        if(!sig.verify(rawToDer(decode(p[2]))))throw new IllegalArgumentException("signature");
        Claims c=parser.claims(new String(decode(p[1]),StandardCharsets.UTF_8));
        if(c.schema!=1||c.revision<1||c.version<1||c.version!=binding.version||!binding.app.equals(c.app)||!binding.uid.equals(c.uid)||!binding.deviceId.equals(c.deviceId)||!valid(c.licenseId,"[A-Za-z0-9_-]{32}")||!valid(c.challengeId,"[A-Za-z0-9_-]{32}")||(!"trial".equals(c.tier)&&!"full".equals(c.tier))||c.issuedAt<=0||c.expiresAt<=c.issuedAt||c.licenseExpiresAt<c.expiresAt||c.expiresAt-c.issuedAt>MAX_OFFLINE)throw new IllegalArgumentException("claims");
        // These signed display flags can never weaken the time, device or session gate.
        if(c.permanent&&(!"full".equals(c.tier)||c.licenseExpiresAt!=PERMANENT_COMPAT_EXPIRY)||c.automaticTrial&&(!"trial".equals(c.tier)||c.permanent))throw new IllegalArgumentException("claims");
        return c;
    }
    public Anchor acceptFresh(String token,String expectedChallenge,Binding binding,Clock requestStart,Clock received)throws Exception{
        Claims c=verify(token,binding);
        if(!c.challengeId.equals(expectedChallenge)||requestStart.boot<0||received.boot!=requestStart.boot||requestStart.elapsed<0||received.elapsed<requestStart.elapsed||received.elapsed-requestStart.elapsed>=c.expiresAt-c.issuedAt)throw new IllegalArgumentException("freshness");
        return new Anchor(token,requestStart.boot,requestStart.elapsed);
    }
    /** Read a license identifier only from a correctly signed, exact-bound lease.
     * The online renewal still requires fresh server challenge and hardware proof. */
    public String boundLicenseId(Anchor anchor,Binding binding){
        try{return anchor==null?null:verify(anchor.token,binding).licenseId;}catch(Exception e){return null;}
    }
    public static final class StatusSnapshot {
        public final String token,licenseId,app,uid,deviceId;
        public final long expiresAt,timestamp;
        StatusSnapshot(String token,Claims claims,long timestamp){this.token=token;this.licenseId=claims.licenseId;this.app=claims.app;this.uid=claims.uid;this.deviceId=claims.deviceId;this.expiresAt=claims.expiresAt;this.timestamp=timestamp;}
    }
    /** Only a currently valid signed lease may make the lightweight check. Estimate server time from
     * the signed issue time and the existing monotonic anchor, never the editable phone wall clock. */
    public StatusSnapshot statusSnapshot(Anchor anchor,Binding binding,Clock now)throws Exception{
        if(check(anchor,binding,now)!=Status.ACTIVE)throw new IllegalArgumentException("inactive lease");
        Claims claims=verify(anchor.token,binding);
        return new StatusSnapshot(anchor.token,claims,Math.addExact(claims.issuedAt,now.elapsed-anchor.requestElapsed));
    }
    public Status check(Anchor anchor,Binding binding,Clock now){
        try{
            if(anchor==null||now==null||now.boot<0||now.boot!=anchor.boot||anchor.requestElapsed<0||now.elapsed<anchor.requestElapsed)return Status.RECHECK_REQUIRED;
            Claims c=verify(anchor.token,binding);
            return now.elapsed-anchor.requestElapsed>=c.expiresAt-c.issuedAt?Status.EXPIRED:Status.ACTIVE;
        }catch(Exception e){return Status.RECHECK_REQUIRED;}
    }
    /** Read-only user-facing metadata from the signed, exact-bound, currently active lease.
     * No token, device ID, license ID or challenge is exposed to the presentation layer.
     */
    public static final class DisplayInfo {
        public final String tier;
        public final boolean permanent,automaticTrial;
        public final long issuedAt,licenseExpiresAt,offlineUntil,estimatedServerTime;
        private DisplayInfo(Claims c,long now){
            tier=c.tier;permanent=c.permanent;automaticTrial=c.automaticTrial;issuedAt=c.issuedAt;licenseExpiresAt=c.licenseExpiresAt;offlineUntil=c.expiresAt;estimatedServerTime=now;
        }
        public long remainingMillis(){return Math.max(0L,licenseExpiresAt-estimatedServerTime);}
    }
    public DisplayInfo displayInfo(Anchor anchor,Binding binding,Clock now){
        try{
            if(check(anchor,binding,now)!=Status.ACTIVE)return null;
            Claims c=verify(anchor.token,binding);
            return new DisplayInfo(c,Math.addExact(c.issuedAt,now.elapsed-anchor.requestElapsed));
        }catch(Exception e){return null;}
    }
    // JOSE ES256 uses fixed-width unsigned r||s; Java Signature expects ASN.1 DER.
    static byte[] rawToDer(byte[] raw){
        if(raw.length!=64)throw new IllegalArgumentException("signature length");
        byte[] r=integer(Arrays.copyOfRange(raw,0,32)),s=integer(Arrays.copyOfRange(raw,32,64));
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(0x30);out.write(r.length+s.length);out.write(r,0,r.length);out.write(s,0,s.length);return out.toByteArray();
    }
    private static byte[] integer(byte[] a){
        int start=0;while(start<a.length-1&&a[start]==0)start++;
        boolean pad=(a[start]&0x80)!=0;int n=a.length-start;
        byte[] out=new byte[2+n+(pad?1:0)];out[0]=2;out[1]=(byte)(out.length-2);
        System.arraycopy(a,start,out,2+(pad?1:0),n);return out;
    }
}

