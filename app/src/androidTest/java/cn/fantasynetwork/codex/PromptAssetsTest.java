package cn.fantasynetwork.codex;

import static org.junit.Assert.assertEquals;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.InputStream;
import java.security.MessageDigest;

@RunWith(AndroidJUnit4.class)
public class PromptAssetsTest {
    @Test
    public void selectedPromptsMatchBundledCodexCatalog() throws Exception {
        Context context = ApplicationProvider.getApplicationContext();
        assertEquals(
                "a91357a1cd2727a0be06d461248d6e3a7274746e38108f548a3adf2cc2430415",
                sha256(context, CodexInstructions.assetForModel("gpt-5.6-sol"))
        );
        assertEquals(
                "aa47d2dee261594c4944241b646088730d74d87afa4da8d2da0554540a5e7623",
                sha256(context, CodexInstructions.assetForModel("gpt-6.2-sol"))
        );
        assertEquals(
                "2351631dfc5644dc5a45eaaca4139475bd02810ee6cb792d058b551559b3242e",
                sha256(context, CodexInstructions.assetForModel("gpt-5.5"))
        );
        assertEquals(
                "6e6764ceea97183f373eff816da7f40d49fbb1411f03db7d45196a14d1dff270",
                sha256(context, CodexInstructions.assetForModel("deepseek-v4.1-flash"))
        );
    }

    private static String sha256(Context context, String asset) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = context.getAssets().open(asset)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        StringBuilder result = new StringBuilder();
        for (byte value : digest.digest()) {
            result.append(String.format("%02x", value));
        }
        return result.toString();
    }
}
