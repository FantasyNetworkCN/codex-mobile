package cn.fantasynetwork.codex;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;

public class SkillCatalogTest {
    @Test
    public void parsesSkillMetadataAndKeepsReadableProjectPath() {
        String markdown = "---\n"
                + "name: release-check\n"
                + "description: Verify release builds before delivery\n"
                + "---\n\n"
                + "# Release check\n";
        SkillCatalog.Entry entry = SkillCatalog.parse(
                "release",
                ".agents/skills/release/SKILL.md",
                markdown
        );
        String instructions = SkillCatalog.format("r0", Collections.singletonList(entry));

        assertTrue(instructions.contains("release-check"));
        assertTrue(instructions.contains("Verify release builds before delivery"));
        assertTrue(instructions.contains(
                "r0/.agents/skills/release/SKILL.md"
        ));
        assertEquals("release-check", entry.name);
    }
}
