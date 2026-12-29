package me.stormgrizli.stormcoreplugin.oculus;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/** Splits a line into words and Oculus tags for the editor, and inserts / removes tags. */
public final class TagText {

    /** A word or a tag: {@code text.substring(start, end)}. */
    public record Token(String value, int start, int end, boolean tag) {
    }

    private static final Pattern TAG = Pattern.compile("\\[\\[|\\[[a-z_]+(?::\\d+)?]");

    private TagText() {
    }

    /** The bare words, for those who can't do anything with tags. */
    public static String strip(final String text) {
        return TAG.matcher(text).replaceAll(match -> match.group().equals("[[") ? "[" : "").replaceAll(" {2,}", " ").trim();
    }

    /**
     * @param tagIds ids from Oculus. A tag with another number than the listed one
     *               ({@code [pause:40]} for {@code pause:20}) counts too; {@code [[} is a plain bracket.
     */
    public static List<Token> tokens(final String text, final Collection<String> tagIds) {
        final List<Token> tokens = new ArrayList<>();
        int word = -1;
        int i = 0;
        while (i < text.length()) {
            final char c = text.charAt(i);
            if (Character.isWhitespace(c)) {
                addWord(tokens, text, word, i);
                word = -1;
                i++;
                continue;
            }
            if (c == '[' && !text.startsWith("[[", i)) {
                final int close = text.indexOf(']', i);
                if (close > 0 && isTag(text.substring(i + 1, close), tagIds)) {
                    addWord(tokens, text, word, i);
                    word = -1;
                    tokens.add(new Token(text.substring(i, close + 1), i, close + 1, true));
                    i = close + 1;
                    continue;
                }
            }
            if (word < 0) {
                word = i;
            }
            i += text.startsWith("[[", i) ? 2 : 1;
        }
        addWord(tokens, text, word, text.length());
        return tokens;
    }

    private static void addWord(final List<Token> tokens, final String text, final int start, final int end) {
        if (start >= 0) {
            tokens.add(new Token(text.substring(start, end), start, end, false));
        }
    }

    private static boolean isTag(final String content, final Collection<String> tagIds) {
        return tagIds.contains(content)
                || content.matches("[^:]+:\\d+") && tagIds.stream().anyMatch(id -> id.matches("[^:]+:\\d+") && name(id).equals(name(content)));
    }

    private static String name(final String id) {
        return id.substring(0, id.indexOf(':'));
    }

    public static String insert(final String text, final int offset, final String tagId) {
        final String before = text.substring(0, offset);
        // A bracket right before the tag would turn it into the escape "[[".
        return before + (before.endsWith("[") ? " " : "") + "[" + tagId + "]" + text.substring(offset);
    }

    public static String remove(final String text, final Token token) {
        final String before = text.substring(0, token.start());
        final String after = text.substring(token.end());
        return before.endsWith(" ") && after.startsWith(" ") ? before + after.substring(1) : before + after;
    }
}
