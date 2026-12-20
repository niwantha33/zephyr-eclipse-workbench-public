// SPDX-License-Identifier: Apache-2.0
package io.github.niwantha33.zew.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Reads a project's {@code .zew-rules} file — the YAML-style setup from the
 * rules document — into a {@link CodeRuleConfig}.
 *
 * <pre>
 * version: 1
 * packs:
 *   - RELIABILITY v1.0
 * severity:
 *   REL-02: required
 * off:
 *   - HP-05
 * </pre>
 *
 * <p>The parser is a small bounded line reader, not a YAML library: the
 * config format is a fixed subset, and a bad line must never break a run.
 * The backward-compatibility contract is enforced here, and every case
 * only ever produces a warning:</p>
 * <ul>
 *   <li>unknown rule ID — warned, ignored;</li>
 *   <li>retired rule ID — warned with what replaced it, ignored;</li>
 *   <li>config or pack version newer than this loader knows — warned, and
 *       what is understood is still applied;</li>
 *   <li>a rule the catalogue knows but that is not implemented yet — the
 *       setting is accepted and warned that it has no effect yet;</li>
 *   <li>a malformed line — warned, skipped, the rest still parses.</li>
 * </ul>
 * A null or blank config means pack defaults with no warnings.
 */
public final class CodeRuleConfigLoader {
    private CodeRuleConfigLoader() {}

    /** Load with the default v1.0 registry. */
    public static CodeRuleConfig load(String text) {
        return load(text, CodeRuleRegistry.v1());
    }

    /** Load against a given registry, so tests can use a registry with retired rules. */
    public static CodeRuleConfig load(String text, CodeRuleRegistry registry) {
        var warnings = new ArrayList<String>();
        if (text == null || text.isBlank()) return CodeRuleConfig.defaults();
        int version = CodeRuleConfig.CURRENT_VERSION;
        var overrides = new LinkedHashMap<String, CodeSeverity>();
        var off = new LinkedHashSet<String>();
        var hp02Allowed = new LinkedHashSet<String>();
        var hp02Excluded = new LinkedHashSet<String>();
        var defaults = CodeRuleConfig.ReadabilityLimits.defaults();
        int maxCodeLines = defaults.maxCodeLines();
        int maxDecisionScore = defaults.maxDecisionScore();
        int maxNesting = defaults.maxNesting();
        String section = "";
        var lines = text.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            String raw = stripComment(lines[i]);
            String line = raw.strip();
            int lineNo = i + 1;
            if (line.isEmpty()) continue;
            if (line.startsWith("hp01-max-code-lines:")) {
                maxCodeLines = readLimit(line, lineNo, maxCodeLines, 1000, warnings);
                section = "";
                continue;
            }
            if (line.startsWith("hp01-max-decision-score:")) {
                maxDecisionScore = readLimit(line, lineNo, maxDecisionScore, 100, warnings);
                section = "";
                continue;
            }
            if (line.startsWith("hp06-max-nesting:")) {
                maxNesting = readLimit(line, lineNo, maxNesting, 16, warnings);
                section = "";
                continue;
            }
            if (line.startsWith("version:")) {
                String value = line.substring("version:".length()).strip();
                try {
                    int parsedVersion = Integer.parseInt(value);
                    if (parsedVersion <= 0) throw new NumberFormatException("Nonpositive version");
                    version = parsedVersion;
                    if (version > CodeRuleConfig.CURRENT_VERSION) {
                        warnings.add("Config version " + version + " is newer than supported "
                                + "version " + CodeRuleConfig.CURRENT_VERSION
                                + " (line " + lineNo + ") — applying what is understood.");
                    }
                } catch (NumberFormatException error) {
                    warnings.add("Could not read config version '" + value + "' (line "
                            + lineNo + ") — keeping version " + version + ".");
                }
                section = "";
                continue;
            }
            if (line.equals("packs:") || line.equals("severity:") || line.equals("off:")
                    || line.equals("hp02-allow:") || line.equals("hp02-exclude:")) {
                section = line.substring(0, line.length() - 1);
                continue;
            }
            if (line.endsWith(":")) {
                warnings.add("Unknown section '" + line + "' (line " + lineNo + ") — ignored.");
                section = "";
                continue;
            }
            switch (section) {
                case "packs" -> readPack(line, lineNo, registry, warnings);
                case "severity" -> readSeverity(line, lineNo, registry, overrides, warnings);
                case "off" -> readOff(line, lineNo, registry, off, warnings);
                case "hp02-allow" -> readHp02(line, lineNo, hp02Allowed, false, warnings);
                case "hp02-exclude" -> readHp02(line, lineNo, hp02Excluded, true, warnings);
                default -> warnings.add("Could not understand line " + lineNo
                        + " ('" + line + "') — ignored.");
            }
        }
        return new CodeRuleConfig(version, overrides, off, warnings, hp02Allowed, hp02Excluded,
                new CodeRuleConfig.ReadabilityLimits(maxCodeLines, maxDecisionScore, maxNesting));
    }

    private static void readPack(String line, int lineNo, CodeRuleRegistry registry,
                                 List<String> warnings) {
        if (!line.startsWith("- ")) {
            warnings.add("Could not understand line " + lineNo + " ('" + line + "') — ignored.");
            return;
        }
        String[] parts = line.substring(2).strip().split("\\s+");
        String pack = parts[0];
        String supported = registry.packVersions().get(pack);
        if (supported == null) {
            warnings.add("Unknown pack '" + pack + "' (line " + lineNo + ") — ignored.");
            return;
        }
        if (parts.length > 1) {
            String requested = parts[1].startsWith("v") ? parts[1].substring(1) : parts[1];
            if (!requested.equals(supported)) {
                warnings.add("Pack " + pack + " version v" + requested + " is not supported; "
                        + "using v" + supported + " rules (line " + lineNo + ").");
            }
        }
    }

    private static void readSeverity(String line, int lineNo, CodeRuleRegistry registry,
                                     Map<String, CodeSeverity> overrides, List<String> warnings) {
        int colon = line.indexOf(':');
        if (colon < 0) {
            warnings.add("Could not understand line " + lineNo + " ('" + line + "') — ignored.");
            return;
        }
        String id = line.substring(0, colon).strip();
        String value = line.substring(colon + 1).strip().toLowerCase(java.util.Locale.ROOT);
        if (!checkRuleReference(id, lineNo, registry, warnings)) return;
        CodeSeverity severity = switch (value) {
            case "required" -> CodeSeverity.REQUIRED;
            case "advisory" -> CodeSeverity.ADVISORY;
            default -> null;
        };
        if (severity == null) {
            warnings.add("Unknown severity '" + value + "' for rule '" + id + "' (line "
                    + lineNo + ") — ignored.");
            return;
        }
        overrides.put(id, severity);
    }

    private static void readOff(String line, int lineNo, CodeRuleRegistry registry,
                                LinkedHashSet<String> off, List<String> warnings) {
        if (!line.startsWith("- ")) {
            warnings.add("Could not understand line " + lineNo + " ('" + line + "') — ignored.");
            return;
        }
        String id = line.substring(2).strip();
        if (!checkRuleReference(id, lineNo, registry, warnings)) return;
        off.add(id);
    }

    /**
     * One rule reference is valid for the config when the catalogue knows
     * it and it is not retired. Anything else is a warning, never an error.
     */
    private static boolean checkRuleReference(String id, int lineNo, CodeRuleRegistry registry,
                                              List<String> warnings) {
        if (registry.isRetired(id)) {
            String replacement = registry.retired().get(id);
            warnings.add("Rule '" + id + "' is retired"
                    + (replacement == null ? "" : " (replaced by '" + replacement + "')")
                    + " (line " + lineNo + ") — ignored.");
            return false;
        }
        var definition = registry.definition(id);
        if (definition == null) {
            warnings.add("Unknown rule ID '" + id + "' (line " + lineNo + ") — ignored.");
            return false;
        }
        if (!definition.implemented()) {
            warnings.add("Rule '" + id + "' is defined in the rules but not implemented yet "
                    + "(line " + lineNo + ") — this setting has no effect yet.");
        }
        return true;
    }

    /** Exact names and relative directory paths only; no wildcard or traversal. */
    private static void readHp02(String line, int lineNo, LinkedHashSet<String> values,
                                 boolean directory, List<String> warnings) {
        String value = line.startsWith("- ") ? line.substring(2).strip() : "";
        boolean valid;
        if (directory) {
            valid = value.length() <= 256 && value.matches("[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)*");
            if (valid) for (String segment : value.split("/")) {
                if (segment.equals(".") || segment.equals("..")) valid = false;
            }
        } else {
            valid = value.matches("[A-Za-z_][A-Za-z_0-9]{0,63}");
        }
        if (!valid || (!values.contains(value) && values.size() >= 128)) {
            warnings.add("Invalid or excessive HP-02 " + (directory ? "directory" : "name")
                    + " exception (line " + lineNo + ") — ignored.");
            return;
        }
        values.add(value);
    }

    /** Invalid values preserve the last valid value (or default) and warn. */
    private static int readLimit(String line, int lineNo, int previous, int max,
                                 List<String> warnings) {
        int colon = line.indexOf(':');
        String value = line.substring(colon + 1).strip();
        if (value.matches("[0-9]{1,4}")) {
            int number = Integer.parseInt(value);
            if (number >= 1 && number <= max) return number;
        }
        warnings.add("Invalid " + line.substring(0, colon) + " (line " + lineNo
                + "): expected integer 1.." + max + " — keeping " + previous + ".");
        return previous;
    }

    private static String stripComment(String line) {
        int hash = line.indexOf('#');
        return hash < 0 ? line : line.substring(0, hash);
    }
}
