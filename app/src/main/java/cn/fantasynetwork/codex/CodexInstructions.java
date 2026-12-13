package cn.fantasynetwork.codex;

import java.util.Locale;

final class CodexInstructions {
    static final String GPT_5_5 = "prompts/gpt_5_5_instructions.txt";
    static final String GPT_5_6 = "prompts/gpt_5_6_sol_instructions.txt";
    static final String GPT_6 = "prompts/gpt_6_2_sol_instructions.txt";
    static final String COMPATIBLE = "prompts/compatible_provider_instructions.txt";

    private CodexInstructions() {
    }

    static String assetForModel(String model) {
        String normalized = model == null ? "" : model.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("gpt-6")) {
            return GPT_6;
        }
        if (normalized.startsWith("gpt-5.6")) {
            return GPT_5_6;
        }
        if (normalized.startsWith("gpt-5.5")) {
            return GPT_5_5;
        }
        return COMPATIBLE;
    }
}
