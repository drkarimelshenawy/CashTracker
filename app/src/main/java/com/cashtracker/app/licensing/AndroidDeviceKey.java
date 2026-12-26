package com.cashtracker.app.licensing;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyInfo;
import android.security.keystore.KeyProperties;
import android.os.Build;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.Certificate;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.UUID;

/** Persistent non-exportable device key. Fresh attested ephemeral evidence on each request.
 * Server must verify both certificate chains, proof binding, app signer/version, and integrity.
 */
public final class AndroidDeviceKey {
    private static final String ALIAS="appcore_licensing_cashtracker_ec_v1";
    private static KeyStore store()throws Exception{KeyStore s=KeyStore.getInstance("AndroidKeyStore");s.load(null);return s;}
    private static String b64(byte[] v){return Base64.getUrlEncoder().withoutPadding().encodeToString(v);}
    private static byte[] hash(byte[] v)throws Exception{return MessageDigest.getInstance("SHA-256").digest(v);}
    private static String hex(byte[] bytes){StringBuilder r=new StringBuilder(bytes.length*2);for(byte b:bytes)r.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return r.toString();}
    private static void generate(String alias,byte[] challenge,boolean strong)throws Exception{
        KeyGenParameterSpec.Builder spec=new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY)
            .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256).setAttestationChallenge(challenge);
        if(Build.VERSION.SDK_INT>=28&&strong)spec.setIsStrongBoxBacked(true);
        KeyPairGenerator gen=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC,"AndroidKeyStore");gen.initialize(spec.build());gen.generateKeyPair();
    }
    private static void newKey(String alias,byte[] challenge)throws Exception{
        if(Build.VERSION.SDK_INT>=28){
            try{generate(alias,challenge,true);return;}
            catch(android.security.keystore.StrongBoxUnavailableException e){if(store().containsAlias(alias))store().deleteEntry(alias);}
        }
        generate(alias,challenge,false);
    }
    private static PrivateKey privateKey(KeyStore s,String alias)throws Exception{
        PrivateKey key=(PrivateKey)s.getKey(alias,null);
        if(key==null)throw new IllegalStateException("missing key");
        KeyInfo info=KeyFactory.getInstance(key.getAlgorithm(),"AndroidKeyStore").getKeySpec(key,KeyInfo.class);
        if(!info.isInsideSecureHardware())throw new IllegalStateException("hardware key required");
        return key;
    }
    private static JSONArray chain(KeyStore s,String alias)throws Exception{
        Certificate[] certs=s.getCertificateChain(alias);if(certs==null||certs.length<2)throw new IllegalStateException("attestation unavailable");
        JSONArray result=new JSONArray();for(Certificate c:certs)result.put(b64(c.getEncoded()));return result;
    }
    private static String sign(PrivateKey key,byte[] data)throws Exception{
        Signature signature=Signature.getInstance("SHA256withECDSA");signature.initSign(key);signature.update(data);return b64(derToRaw(signature.sign()));
    }
    private static byte[] derToRaw(byte[] d){
        if(d.length<8||d.length>72||d[0]!=0x30||(d[1]&255)!=d.length-2)throw new IllegalArgumentException("DER");
        byte[] out=new byte[64];int at=2;
        for(int i=0;i<2;i++){
            if(at+2>d.length||d[at++]!=2)throw new IllegalArgumentException("DER integer");
            int n=d[at++]&255;
            if(n<1||n>33||at+n>d.length||(d[at]&128)!=0||(n>1&&d[at]==0&&(d[at+1]&128)==0))throw new IllegalArgumentException("DER integer");
            int trim=d[at]==0?1:0;int width=n-trim;
            if(width>32)throw new IllegalArgumentException("DER integer");
            System.arraycopy(d,at+trim,out,i*32+32-width,width);at+=n;
        }
        if(at!=d.length)throw new IllegalArgumentException("DER trailing");return out;
    }
    public synchronized String deviceId()throws Exception{
        KeyStore s=store();privateKey(s,ALIAS);return hex(hash(s.getCertificate(ALIAS).getPublicKey().getEncoded()));
    }
    /** Lightweight status proof uses the existing attested key only. No key generation or Play Integrity call. */
    public synchronized JSONObject statusProof(String challenge,String expectedDeviceId)throws Exception{
        if(challenge==null||!challenge.startsWith("appcore-licensing-status-v1:")||challenge.length()>8192)throw new IllegalArgumentException("status challenge");
        KeyStore s=store();PrivateKey key=privateKey(s,ALIAS);
        byte[] spki=s.getCertificate(ALIAS).getPublicKey().getEncoded();
        if(!hex(hash(spki)).equals(expectedDeviceId))throw new IllegalStateException("device changed");
        return new JSONObject().put("publicKey",b64(spki)).put("signature",sign(key,challenge.getBytes(StandardCharsets.UTF_8)));
    }
    public synchronized JSONObject evidence(String challenge)throws Exception{
        if(challenge==null||!challenge.startsWith("appcore-licensing-v1:")||challenge.length()>512)throw new IllegalArgumentException("challenge");
        byte[] message=challenge.getBytes(StandardCharsets.UTF_8),challengeDigest=hash(message);
        KeyStore s=store();
        if(!s.containsAlias(ALIAS)){newKey(ALIAS,challengeDigest);s=store();}
        PrivateKey persistent=privateKey(s,ALIAS);String id=deviceId();
        byte[] spki=s.getCertificate(ALIAS).getPublicKey().getEncoded();
        String ephemeral="appcore_licensing_eph_"+UUID.randomUUID();
        byte[] bound=(challenge+":"+id).getBytes(StandardCharsets.UTF_8);
        try{
            newKey(ephemeral,hash(bound));KeyStore es=store();
            JSONObject attestation=new JSONObject().put("persistentChain",chain(s,ALIAS)).put("freshChain",chain(es,ephemeral))
                .put("freshSignature",sign(privateKey(es,ephemeral),bound));
            return new JSONObject().put("publicKey",b64(spki)).put("signature",sign(persistent,message)).put("attestation",attestation);
        }finally{KeyStore end=store();if(end.containsAlias(ephemeral))end.deleteEntry(ephemeral);}
    }
}

