package com.cashtracker.app.licensing;

import android.content.Context;
import android.util.Base64;
import com.google.android.gms.tasks.Tasks;
import com.google.android.play.core.integrity.IntegrityManagerFactory;
import com.google.android.play.core.integrity.StandardIntegrityManager;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.TimeUnit;

/** Direct Standard Play Integrity, not the Firebase App Check token. Invoke off the main thread. */
public final class PlayIntegrityToken {
    private final StandardIntegrityManager manager;
    private static final long PROJECT_NUMBER=316863421809L;
    public PlayIntegrityToken(Context context){manager=IntegrityManagerFactory.createStandard(context.getApplicationContext());}
    public String request(String challenge,String deviceId)throws Exception{
        String hash=Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest((challenge+":"+deviceId).getBytes(StandardCharsets.UTF_8)),Base64.URL_SAFE|Base64.NO_PADDING|Base64.NO_WRAP);
        var provider=Tasks.await(manager.prepareIntegrityToken(StandardIntegrityManager.PrepareIntegrityTokenRequest.builder().setCloudProjectNumber(PROJECT_NUMBER).build()),30,TimeUnit.SECONDS);
        return Tasks.await(provider.request(StandardIntegrityManager.StandardIntegrityTokenRequest.builder().setRequestHash(hash).build()),30,TimeUnit.SECONDS).token();
    }
}

