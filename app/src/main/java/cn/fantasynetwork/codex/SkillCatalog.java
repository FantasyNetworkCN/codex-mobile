package cn.fantasynetwork.codex;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class SkillCatalog {
    private static final Pattern NAME = Pattern.compile(
            "(?m)^name:\\s*[\"']?([^\\r\\n\"']+)[\"']?\\s*$"
    );
    private static final Pattern DESCRIPTION = Pattern.compile(
            "(?m)^description:\\s*[\"']?([^\\r\\n\"']+)[\"']?\\s*$"
    );

    private SkillCatalog() {
    }

    static Entry parse(String directoryName, String path, String markdown) {
        String name = firstMatch(NAME, markdown);
        String description = firstMatch(DESCRIPTION, markdown);
        if (name.isEmpty()) {
            name = directoryName;
        }
        if (description.isEmpty()) {
            description = firstBodyLine(markdown);
        }
        return new Entry(name, description, path);
    }

    static String format(String alias, List<Entry> entries) {
        if (entries == null || entries.isEmpty()) {
            return "";
        }
        StringBuilder value = new StringBuilder("<skills_instructions>\n")
                .append("## Skills\n")
                .append("A skill is a set of local instructions to follow that is stored in a ")
                .append("`SKILL.md` file. Read the complete file with `read_file` before ")
                .append("taking task actions.\n")
                .append("### Skill roots\n")
                .append("- ")
                .append(alias)
                .append(" = selected project root\n")
                .append("### Available skills\n");
        for (Entry entry : entries) {
            value.append("- ")
                    .append(entry.name)
                    .append(": ")
                    .append(entry.description)
                    .append(" (file: ")
                    .append(alias)
                    .append("/")
                    .append(entry.path)
                    .append(")\n");
        }
        return value.append("</skills_instructions>").toString();
    }

    private static String firstMatch(Pattern pattern, String value) {
        Matcher matcher = pattern.matcher(value == null ? "" : value);
        return matcher.find() ? matcher.group(1).trim() : "";
    }

    private static String firstBodyLine(String markdown) {
        if (markdown == null) {
            return "";
        }
        String[] lines = markdown.replace("\r\n", "\n").split("\n");
        boolean frontMatter = lines.length > 0 && "---".equals(lines[0].trim());
        boolean inFrontMatter = frontMatter;
        for (int index = frontMatter ? 1 : 0; index < lines.length; index++) {
            String line = lines[index].trim();
            if (inFrontMatter) {
                if ("---".equals(line)) {
                    inFrontMatter = false;
                }
                continue;
            }
            if (!line.isEmpty() && !line.startsWith("#")) {
                return line;
            }
        }
        return "";
    }

    static final class Entry {
        final String name;
        final String description;
        final String path;

        Entry(String name, String description, String path) {
            this.name = name;
            this.description = description;
            this.path = path;
        }
    }
}
