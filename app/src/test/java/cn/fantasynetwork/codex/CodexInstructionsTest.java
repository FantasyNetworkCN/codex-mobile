package cn.fantasynetwork.codex;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class CodexInstructionsTest {
    @Test
    public void selectsExactPromptForOfficialModelFamilies() {
        assertEquals(
                CodexInstructions.GPT_5_6,
                CodexInstructions.assetForModel("gpt-5.6-sol")
        );
        assertEquals(
                CodexInstructions.GPT_5_6,
                CodexInstructions.assetForModel("GPT-5.6-terra")
        );
        assertEquals(
                CodexInstructions.GPT_6,
                CodexInstructions.assetForModel("gpt-6.2-sol")
        );
        assertEquals(
                CodexInstructions.GPT_5_5,
                CodexInstructions.assetForModel("gpt-5.5")
        );
        assertEquals(
                CodexInstructions.COMPATIBLE,
                CodexInstructions.assetForModel("deepseek-v4.1-flash")
        );
    }
}
