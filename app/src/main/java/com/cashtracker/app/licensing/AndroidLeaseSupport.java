package com.cashtracker.app.licensing;

import android.content.Context;
import android.os.SystemClock;
import android.provider.Settings;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.Base64;
import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;

/** Android adapters, not wired into UI until the isolated Worker is provisioned. */
public final class AndroidLeaseSupport implements LeaseGate.Parser {
    private static final String ALIAS="appcore_licensing_anchor_hmac_v1";
    private final Context context;
    private final AtomicFile storage;
    public AndroidLeaseSupport(Context context){
        this.context=context.getApplicationContext();
        this.storage=new AtomicFile(new File(this.context.getNoBackupFilesDir(),"appcore-lease-v1.json"));
    }
    private static String text(JSONObject j,String k)throws Exception{
        Object v=j.get(k);if(!(v instanceof String))throw new IllegalArgumentException(k);return (String)v;
    }
    private static long number(JSONObject j,String k)throws Exception{
        Object v=j.get(k);if(!(v instanceof Integer)&&!(v instanceof Long))throw new IllegalArgumentException(k);return ((Number)v).longValue();
    }
    private static boolean optionalBoolean(JSONObject j,String k)throws Exception{
        if(!j.has(k))return false;Object v=j.get(k);if(!(v instanceof Boolean))throw new IllegalArgumentException(k);return (Boolean)v;
    }
    public LeaseGate.Header header(String json)throws Exception{
        JSONObject j=new JSONObject(json);
        return new LeaseGate.Header(text(j,"alg"),text(j,"typ"),text(j,"kid"));
    }
    public LeaseGate.Claims claims(String json)throws Exception{
        JSONObject j=new JSONObject(json);
        return new LeaseGate.Claims(number(j,"schema"),text(j,"app"),text(j,"uid"),text(j,"deviceId"),text(j,"licenseId"),text(j,"challengeId"),text(j,"tier"),number(j,"version"),number(j,"issuedAt"),number(j,"expiresAt"),number(j,"licenseExpiresAt"),number(j,"revision"),optionalBoolean(j,"permanent"),optionalBoolean(j,"autoTrial"));
    }
    public LeaseGate.Clock clock(){
        long boot=-1;
        try{boot=Settings.Global.getInt(context.getContentResolver(),Settings.Global.BOOT_COUNT);}catch(Exception ignored){}
        return new LeaseGate.Clock(boot,SystemClock.elapsedRealtime());
    }
    private SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new IllegalStateException("anchor key missing");
        KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256,"AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_SIGN|KeyProperties.PURPOSE_VERIFY).setDigests(KeyProperties.DIGEST_SHA256).build());
        return gen.generateKey();
    }
    private byte[] mac(String payload,boolean create)throws Exception{
        Mac m=Mac.getInstance("HmacSHA256");m.init(key(create));return m.doFinal(payload.getBytes(StandardCharsets.UTF_8));
    }
    public synchronized void save(LeaseGate.Anchor anchor)throws Exception{
        String payload=new JSONObject().put("token",anchor.token).put("boot",anchor.boot).put("elapsed",anchor.requestElapsed).toString();
        JSONObject envelope=new JSONObject().put("payload",payload).put("mac",Base64.getUrlEncoder().withoutPadding().encodeToString(mac(payload,true)));
        FileOutputStream out=storage.startWrite();
        try{out.write(envelope.toString().getBytes(StandardCharsets.UTF_8));storage.finishWrite(out);}catch(Exception e){storage.failWrite(out);throw e;}
    }
    public synchronized LeaseGate.Anchor load(){
        try{
            if(storage.getBaseFile().length()>32768)return null;
            JSONObject envelope=new JSONObject(new String(storage.readFully(),StandardCharsets.UTF_8));String payload=text(envelope,"payload");
            byte[] expected=Base64.getUrlDecoder().decode(text(envelope,"mac"));
            if(!MessageDigest.isEqual(expected,mac(payload,false)))return null;
            JSONObject j=new JSONObject(payload);return new LeaseGate.Anchor(text(j,"token"),number(j,"boot"),number(j,"elapsed"));
        }catch(Exception e){return null;}
    }
    public synchronized void clear(){
        storage.delete();
        // If deletion did not take effect, retire only the anchor MAC key; never delete the device identity or business data.
        if(storage.getBaseFile().exists())try{
            KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);ks.deleteEntry(ALIAS);
            if(ks.containsAlias(ALIAS))throw new IllegalStateException("anchor invalidation failed");
        }catch(Exception e){throw new IllegalStateException("anchor invalidation failed",e);}
    }
}

