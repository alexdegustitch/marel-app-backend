package com.aleksandarparipovic.marel_app.operation;

import com.aleksandarparipovic.marel_app.variant_attribute.VariantAttributeOption;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * V92 — the text rules of a placeholder operation name ("Montaža {Navrtka}
 * {Šraf} šraf"). The frontend's {@code operationNameTemplate.ts} fills the
 * same placeholders the same way when the cart creates the operation; this is
 * the server half that rebuilds the name later.
 *
 * <p>A placeholder carries the NAME of a binding attribute, compared without
 * case; it is replaced by the CODE of the bound value, or the full value when
 * the value has no code. Double spaces collapse.
 */
public final class OperationNameTemplate {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{([^{}]+)\\}");
    private static final Locale SR = Locale.forLanguageTag("sr");

    private OperationNameTemplate() {
    }

    public static boolean hasPlaceholders(String template) {
        return template != null && PLACEHOLDER.matcher(template).find();
    }

    /** Key for comparing an attribute name to a placeholder. */
    public static String key(String attributeName) {
        return attributeName == null ? "" : attributeName.trim().toLowerCase(SR);
    }

    /** What stands in a name for the value: its code, or the value itself. */
    public static String labelOf(VariantAttributeOption option) {
        String code = option.getCode() == null ? null : option.getCode().trim();
        return code != null && !code.isEmpty() ? code : option.getValue();
    }

    /** Whitespace as the frontend leaves it: runs collapsed, ends trimmed. */
    public static String normalize(String name) {
        return name == null ? "" : name.replaceAll("\\s{2,}", " ").trim();
    }

    /**
     * Fills every placeholder from {@code labelsByKey} ({@link #key} of the
     * attribute name → label). Returns NULL when any placeholder has no label —
     * such a template cannot produce a name, and the caller keeps the old one.
     */
    public static String render(String template, Map<String, String> labelsByKey) {
        if (template == null) {
            return null;
        }
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String label = labelsByKey.get(key(matcher.group(1)));
            if (label == null) {
                return null;
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(label));
        }
        matcher.appendTail(out);
        return normalize(out.toString());
    }

    /** The labels an operation's current binding puts into its name. */
    public static Map<String, String> labelsOf(Operation operation) {
        Map<String, String> labels = new java.util.HashMap<>();
        for (OperationVariantOption binding : operation.getVariantBindings()) {
            labels.put(key(binding.getAttribute().getName()), labelOf(binding.getOption()));
        }
        return labels;
    }

    /**
     * The template with every placeholder naming {@code oldName} renamed to
     * {@code newName} — what an attribute rename does to templates. Other
     * placeholders and the surrounding text are left exactly as they were.
     */
    public static String renamePlaceholder(String template, String oldName, String newName) {
        if (template == null) {
            return null;
        }
        String oldKey = key(oldName);
        Matcher matcher = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String replacement = key(matcher.group(1)).equals(oldKey)
                    ? "{" + newName.trim() + "}"
                    : matcher.group();
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }
}
