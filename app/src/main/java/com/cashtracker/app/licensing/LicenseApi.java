package com.cashtracker.app.licensing;

import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import javax.net.ssl.HttpsURLConnection;

/** Explicit online activation/renewal client; caller must supply fresh verified Firebase tokens.
 * No persistent credentials and no fallback to an unverified endpoint.
 */
public final class LicenseApi {
    public static final String EXPECTED_ENDPOINT="https://appcore-licensing.dr-karimelshenawy.workers.dev";
    private final String endpoint;
    private final LeaseGate gate;
    private final AndroidLeaseSupport storage;
    private final AndroidDeviceKey device;
    private final PlayIntegrityToken integrity;
    public LicenseApi(String endpoint,LeaseGate gate,AndroidLeaseSupport storage,AndroidDeviceKey device,PlayIntegrityToken integrity){
        if(!EXPECTED_ENDPOINT.equals(endpoint))throw new IllegalArgumentException("licensing endpoint unconfigured");
        this.endpoint=endpoint;this.gate=gate;this.storage=storage;this.device=device;this.integrity=integrity;
    }
    public static final class HttpFailure extends Exception {
        public final int status; public final String code;
        HttpFailure(int status,String code){super("licensing_http_"+status+":"+code);this.status=status;this.code=code;}
    }
    private static String errorCode(HttpsURLConnection c){
        try(InputStream in=c.getErrorStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
            if(in==null)return "unknown"; byte[] b=new byte[512];int n;
            while((n=in.read(b))!=-1){if(out.size()+n>4096)return "unknown";out.write(b,0,n);}
            String code=new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8)).optString("error","");
            return code.matches("[a-z_]{1,64}")?code:"unknown";
        }catch(Exception e){return "unknown";}
    }
    private JSONObject post(String action,JSONObject payload,String googleToken,String appCheck)throws Exception{
        if(googleToken==null||googleToken.isEmpty()||appCheck==null||appCheck.isEmpty())throw new IllegalArgumentException("verified tokens required");
        HttpsURLConnection c=(HttpsURLConnection)new URL(endpoint+"/v1/apps/cashtracker/"+action).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(10000);c.setReadTimeout(15000);c.setRequestMethod("POST");c.setDoOutput(true);c.setUseCaches(false);
        c.setRequestProperty("Content-Type","application/json");c.setRequestProperty("Authorization","Bearer "+googleToken);c.setRequestProperty("X-Firebase-AppCheck",appCheck);
        byte[] bytes=payload.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length>65536)throw new IllegalArgumentException("request too large");
        c.setFixedLengthStreamingMode(bytes.length);
        try{
            try(var out=c.getOutputStream()){out.write(bytes);}
            int status=c.getResponseCode();
            if(status!=200)throw new HttpFailure(status,errorCode(c));
            try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] b=new byte[4096];int n;
                while((n=in.read(b))!=-1){if(out.size()+n>32768)throw new IllegalStateException("response too large");out.write(b,0,n);}
                return new JSONObject(new String(out.toByteArray(),StandardCharsets.UTF_8));
            }
        }finally{c.disconnect();}
    }
    /** Use one fresh challenge per attempt. Neither a cached lease nor old response can re-anchor time. */
    public LicenseStatusContract.Outcome checkStatus(LeaseGate.StatusSnapshot snapshot,String googleToken,String appCheck)throws Exception{
        String nonce=LicenseStatusContract.newNonce();
        String challenge=LicenseStatusContract.challenge(snapshot,nonce);
        JSONObject proof=device.statusProof(challenge,snapshot.deviceId)
            .put("lease",snapshot.token).put("nonce",nonce).put("timestamp",snapshot.timestamp);
        JSONObject response=post("status",proof,googleToken,appCheck);
        // A status response must never carry a replacement authorization lease.
        if(response.has("lease"))return LicenseStatusContract.Outcome.UNKNOWN;
        return LicenseStatusContract.validate(snapshot,nonce,response.opt("confirmed"),response.opt("status"),response.opt("nonce"),response.opt("serverTime"),response.opt("leaseExpiresAt"));
    }
    public synchronized LeaseGate.Anchor authorize(String action,String code,String licenseId,String uid,long version,String googleToken,String appCheck)throws Exception{
        java.util.Objects.requireNonNull(integrity,"activation requires full attestation");
        if(!"activate".equals(action)&&!"renew".equals(action))throw new IllegalArgumentException("action");
        if(uid==null||uid.isEmpty()||version<1)throw new IllegalArgumentException("identity");
        JSONObject challenge=post("challenge",new JSONObject().put("version",version),googleToken,appCheck);
        String id=challenge.getString("id"),value=challenge.getString("challenge");
        if(!id.matches("[A-Za-z0-9_-]{32}")||!value.equals("appcore-licensing-v1:cashtracker:"+uid+":"+version+":"+id))throw new IllegalArgumentException("challenge mismatch");
        JSONObject request=device.evidence(value).put("challengeId",id);
        request.getJSONObject("attestation").put("integrityToken",integrity.request(value,device.deviceId()));
        if("renew".equals(action)){if(licenseId==null||!licenseId.matches("[A-Za-z0-9_-]{32}"))throw new IllegalArgumentException("license ID");request.put("licenseId",licenseId);}
        else if(code!=null&&!code.isEmpty())request.put("code",code);
        else if(LicenseAccessPolicy.shouldRequestAutomaticTrial(action,code,licenseId,version))request.put("autoTrial",true);
        LeaseGate.Binding binding=new LeaseGate.Binding("cashtracker",uid,device.deviceId(),version);
        LeaseGate.Clock before=storage.clock();
        JSONObject response=post(action,request,googleToken,appCheck);
        LeaseGate.Anchor anchor=gate.acceptFresh(response.getString("lease"),id,binding,before,storage.clock());
        return anchor; // Caller persists only while the initiating verified account/session is still current.
    }
}

