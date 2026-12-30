package com.k7sunny.nexv1;

import android.graphics.Color;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SyntaxHighlighter {

    // Colors matching IntelliJ/Android Studio dark theme
    private static final int COLOR_KEYWORD = Color.parseColor("#FF7B72"); // Light red / pink
    private static final int COLOR_STRING = Color.parseColor("#A5D6FF");  // Light blue
    private static final int COLOR_COMMENT = Color.parseColor("#8B949E"); // Muted grey
    private static final int COLOR_NUMBER = Color.parseColor("#D2A8FF");  // Purple
    private static final int COLOR_ANNOTATION = Color.parseColor("#FFD580"); // Orange
    private static final int COLOR_CLASS_TYPE = Color.parseColor("#FFA657"); // Orange/Yellow

    // Java/Kotlin/C++/Python/JS Keywords (precompiled into a single alternation regex)
    private static final Pattern PATTERN_NUMBER = Pattern.compile("\\b\\d+\\b");
    private static final Pattern PATTERN_XML_TAG = Pattern.compile("(?<=<|</)[a-zA-Z0-9_.-]+");
    private static final Pattern PATTERN_XML_ATTR = Pattern.compile("[a-zA-Z0-9_.:-]+(?=\\s*=)");
    private static final Pattern PATTERN_XML_BRACKET = Pattern.compile("</?|/?>");
    private static final Pattern PATTERN_KEYWORDS = Pattern.compile(
        "\\b(?:package|import|class|interface|fun|val|var|void|public|private|" +
        "protected|return|if|else|for|while|do|break|continue|new|this|super|" +
        "null|true|false|throw|try|catch|finally|const|static|final|abstract|" +
        "extends|implements|native|volatile|synchronized|transient|override|as|" +
        "is|in|when|object|typeof|let|def|elif|and|or|not|with|from|lambda)\\b"
    );
    private static final Pattern PATTERN_ANNOTATION = Pattern.compile("@[a-zA-Z0-9_]+");
    private static final Pattern PATTERN_STRING_DOUBLE = Pattern.compile("\"[^\"]*\"");
    private static final Pattern PATTERN_STRING_SINGLE = Pattern.compile("'[^']*'");
    private static final Pattern PATTERN_COMMENT_LINE = Pattern.compile("//.*");
    private static final Pattern PATTERN_COMMENT_BLOCK = Pattern.compile("/\\*[^*]*\\*+(?:[^/*][^*]*\\*+)*/");
    private static final Pattern PATTERN_COMMENT_HASH = Pattern.compile("#.*");

    public static Spannable formatCode(String code, String language) {
        if (code == null) return new SpannableStringBuilder("");
        
        SpannableStringBuilder builder = new SpannableStringBuilder(code);
        String lang = (language != null) ? language.toLowerCase(java.util.Locale.US) : "code";

        try {
            // 1. Highlight Numbers
            highlightPattern(builder, PATTERN_NUMBER, COLOR_NUMBER);

            // 2. Highlight XML / HTML tags
            if (lang.equals("xml") || lang.equals("html") || lang.equals("svg") || lang.equals("xhtml")) {
                highlightPattern(builder, PATTERN_XML_TAG, COLOR_KEYWORD);
                highlightPattern(builder, PATTERN_XML_ATTR, COLOR_CLASS_TYPE);
                highlightPattern(builder, PATTERN_XML_BRACKET, COLOR_COMMENT);
            } else {
                // 3. Highlight Keywords (single pass)
                highlightPattern(builder, PATTERN_KEYWORDS, COLOR_KEYWORD);

                // 4. Highlight Annotations
                highlightPattern(builder, PATTERN_ANNOTATION, COLOR_ANNOTATION);
            }

            // 5. Highlight Strings (overrides keywords/numbers inside string literals)
            highlightPattern(builder, PATTERN_STRING_DOUBLE, COLOR_STRING);
            highlightPattern(builder, PATTERN_STRING_SINGLE, COLOR_STRING);

            // 6. Highlight Comments (highest priority, overrides everything)
            highlightPattern(builder, PATTERN_COMMENT_LINE, COLOR_COMMENT);
            highlightPattern(builder, PATTERN_COMMENT_BLOCK, COLOR_COMMENT);
            if (lang.equals("python") || lang.equals("py")) {
                highlightPattern(builder, PATTERN_COMMENT_HASH, COLOR_COMMENT);
            }

        } catch (Exception e) {
            // Fallback to plain text if regex fails
        }

        return builder;
    }

    private static void highlightPattern(SpannableStringBuilder builder, Pattern pattern, int color) {
        Matcher matcher = pattern.matcher(builder);
        while (matcher.find()) {
            builder.setSpan(
                new ForegroundColorSpan(color),
                matcher.start(),
                matcher.end(),
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            );
        }
    }
}
