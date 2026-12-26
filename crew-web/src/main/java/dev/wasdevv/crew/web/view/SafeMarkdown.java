package dev.wasdevv.crew.web.view;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.util.HtmlUtils;

public final class SafeMarkdown {

    private static final Pattern HEADING = Pattern.compile("#{1,6}\\s+(.+)");
    private static final Pattern BULLET = Pattern.compile("[-*•]\\s+(.+)");
    private static final Pattern NUMBERED = Pattern.compile("\\d{1,3}[.)]\\s+(.+)");
    private static final Pattern CODE = Pattern.compile("`([^`\\n]+)`");
    private static final Pattern BOLD = Pattern.compile("\\*\\*([^*\\n]+)\\*\\*");
    private static final Pattern ITALIC = Pattern.compile("(?<![\\w*])\\*([^*\\s][^*\\n]*)\\*(?![\\w*])");
    private static final Pattern REFERENCE = Pattern.compile("\\[(S\\d{1,4})]");

    private final Set<String> knownReferences;

    public SafeMarkdown(Set<String> knownReferences) {
        this.knownReferences = Set.copyOf(knownReferences);
    }

    public String toHtml(String markdown) {
        StringBuilder html = new StringBuilder();
        List<String> paragraph = new ArrayList<>();
        String list = null;
        for (String raw : (markdown == null ? "" : markdown).split("\\R")) {
            String line = raw.strip();
            Matcher bullet = BULLET.matcher(line);
            Matcher numbered = NUMBERED.matcher(line);
            Matcher heading = HEADING.matcher(line);
            String wanted = bullet.matches() ? "ul" : numbered.matches() ? "ol" : null;
            if (wanted == null || !wanted.equals(list)) {
                list = close(html, list);
            }
            if (wanted != null || line.isEmpty() || heading.matches()) {
                flush(html, paragraph);
            }
            if (wanted != null) {
                if (list == null) {
                    html.append('<').append(wanted).append('>');
                    list = wanted;
                }
                html.append("<li>").append(inline(wanted.equals("ul") ? bullet.group(1) : numbered.group(1)))
                        .append("</li>");
            } else if (heading.matches()) {
                html.append("<h4>").append(inline(heading.group(1))).append("</h4>");
            } else if (!line.isEmpty()) {
                paragraph.add(inline(line));
            }
        }
        close(html, list);
        flush(html, paragraph);
        return html.toString();
    }

    private String inline(String text) {
        String safe = HtmlUtils.htmlEscape(text, "UTF-8");
        StringBuilder html = new StringBuilder();
        Matcher code = CODE.matcher(safe);
        int end = 0;
        while (code.find()) {
            html.append(emphasis(safe.substring(end, code.start())));
            html.append("<code>").append(code.group(1)).append("</code>");
            end = code.end();
        }
        return html.append(emphasis(safe.substring(end))).toString();
    }

    private String emphasis(String safe) {
        String bold = BOLD.matcher(safe).replaceAll("<strong>$1</strong>");
        String italic = ITALIC.matcher(bold).replaceAll("<em>$1</em>");
        return REFERENCE.matcher(italic).replaceAll(match -> knownReferences.contains(match.group(1))
                ? "<a class=\"ref\" href=\"#fonte-" + match.group(1) + "\">" + match.group(1) + "</a>"
                : Matcher.quoteReplacement(match.group()));
    }

    private static String close(StringBuilder html, String list) {
        if (list != null) {
            html.append("</").append(list).append('>');
        }
        return null;
    }

    private static void flush(StringBuilder html, List<String> paragraph) {
        if (!paragraph.isEmpty()) {
            html.append("<p>").append(String.join("<br>", paragraph)).append("</p>");
            paragraph.clear();
        }
    }
}
