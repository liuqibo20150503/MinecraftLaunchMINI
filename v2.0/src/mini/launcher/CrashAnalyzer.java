package mini.launcher;

import javax.swing.JTextPane;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extracts the useful part of latest.log / crash-reports without an AI call. */
public final class CrashAnalyzer {

    private static final int MAX_BYTES = 3 * 1024 * 1024;
    private static final Pattern EXCEPTION = Pattern.compile(
            "^(?:Caused by:\\s*)?((?:[a-zA-Z_$][\\w$]*\\.)+[A-Z][\\w$]*(?:Exception|Error))"
                    + "(?::\\s*(.*))?$");
    private static final Pattern THREAD_EXCEPTION = Pattern.compile(
            "^Exception in thread \\\"[^\\\"]*\\\"\\s+(.+)$");

    private CrashAnalyzer() {
    }

    public static final class Issue {
        public final String type;
        public final String message;
        public final List<String> frames;

        Issue(String type, String message, List<String> frames) {
            this.type = type;
            this.message = message;
            this.frames = frames;
        }

        public String title() {
            return message == null || message.isBlank() ? type : type + ": " + message;
        }
    }

    public static final class Report {
        public final Path source;
        public final List<Issue> issues;
        public final List<String> suggestions;
        public final String raw;
        public final String summary;

        Report(Path source, List<Issue> issues, List<String> suggestions, String raw) {
            this.source = source;
            this.issues = issues;
            this.suggestions = suggestions;
            this.raw = raw;
            this.summary = issues.isEmpty()
                    ? "未在日志中找到明显的 Exception / Error。"
                    : "发现 " + issues.size() + " 个异常，首要问题：\n" + issues.get(0).title();
        }
    }

    public static Report analyze(Path gameDir) throws IOException {
        Path source = pickSource(gameDir);
        if (source == null) {
            return new Report(null, List.of(), List.of("没有找到 logs/latest.log 或 crash-reports。先启动一次游戏。"), "");
        }

        String text = readTail(source, MAX_BYTES);
        String[] lines = text.split("\\R", -1);
        List<Issue> issues = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();

        for (int i = 0; i < lines.length; i++) {
            String candidate = cleanLine(lines[i]);
            Matcher matcher = EXCEPTION.matcher(candidate);
            if (!matcher.matches()) {
                Matcher thread = THREAD_EXCEPTION.matcher(candidate);
                if (thread.matches()) {
                    candidate = thread.group(1).trim();
                    matcher = EXCEPTION.matcher(candidate);
                }
            }
            if (!matcher.matches()) continue;

            String type = matcher.group(1);
            String message = matcher.group(2) == null ? "" : matcher.group(2).trim();
            String key = type + "|" + message;
            if (!seen.add(key)) continue;

            List<String> frames = new ArrayList<>();
            for (int j = i + 1; j < lines.length && frames.size() < 5; j++) {
                String frame = lines[j].trim();
                if (frame.startsWith("at ")) {
                    frames.add(frame);
                } else if (!frame.isEmpty() && !frame.startsWith("...")) {
                    break;
                }
            }
            issues.add(new Issue(type, message, frames));
            if (issues.size() >= 12) break;
        }

        List<String> suggestions = suggestionsFor(issues, text);
        return new Report(source, issues, suggestions, text);
    }

    private static Path pickSource(Path gameDir) throws IOException {
        Path crash = PathDetector.newestCrashReport(gameDir);
        Path log = PathDetector.latestLog(gameDir);
        if (crash != null && Files.isRegularFile(crash)) {
            if (!Files.isRegularFile(log)
                    || Files.getLastModifiedTime(crash).compareTo(Files.getLastModifiedTime(log)) >= 0) {
                return crash;
            }
        }
        return Files.isRegularFile(log) ? log : crash;
    }

    private static String readTail(Path file, int maxBytes) throws IOException {
        byte[] data = Files.readAllBytes(file);
        if (data.length <= maxBytes) return new String(data, StandardCharsets.UTF_8);
        byte[] tail = new byte[maxBytes];
        System.arraycopy(data, data.length - maxBytes, tail, 0, maxBytes);
        return new String(tail, StandardCharsets.UTF_8);
    }

    private static String cleanLine(String line) {
        String value = line.trim();
        // Strip common log prefixes such as [12:34:56] [Client thread/ERROR]:
        value = value.replaceFirst("^(?:\\[[^\\]]*\\]\\s*:?\\s*)+", "");
        return value.replaceFirst("^Caused by:\\s*", "Caused by: ");
    }

    private static List<String> suggestionsFor(List<Issue> issues, String raw) {
        String all = (issues.toString() + "\n" + raw).toLowerCase(Locale.ROOT);
        List<String> suggestions = new ArrayList<>();

        if (all.contains("outofmemoryerror") || all.contains("java heap space")) {
            suggestions.add("内存不足：在“性能”卡片把内存调到 4G/6G，并确认使用的是 64 位 Java。");
        }
        if (all.contains("unsatisfiedlinkerror") || all.contains("no lwjgl") || all.contains("glfw")) {
            suggestions.add("原生库/显卡驱动问题：点击“补全文件”重新下载 natives，并更新显卡驱动。");
        }
        if (all.contains("noclassdeffounderror") || all.contains("classnotfoundexception")) {
            suggestions.add("缺少前置模组或 Java 版本不匹配：检查模组依赖，并让 Java 大版本与游戏匹配。");
        }
        if (all.contains("mixin") && (all.contains("apply") || all.contains("failed"))) {
            suggestions.add("Mixin 注入失败：通常是模组冲突或模组不支持当前游戏版本，二分法禁用模组定位。");
        }
        if (all.contains("duplicatemods") || all.contains("modresolutionexception")
                || all.contains("incompatible mod")) {
            suggestions.add("模组解析失败：删除重复/不兼容模组，并确认 Forge/Fabric 版本一致。");
        }
        if (all.contains("opengl") || all.contains("glfw error") || all.contains("pixel format")) {
            suggestions.add("OpenGL 初始化失败：更新显卡驱动，或关闭 OptiFine/光影后重试。");
        }
        if (all.contains("could not find or load main class")) {
            suggestions.add("主类缺失：版本文件可能损坏，使用“补全文件”修复，或重新安装该版本。");
        }
        if (all.contains("java.lang.verifyerror") || all.contains("unsupported class file")) {
            suggestions.add("Java 版本不匹配：例如 1.16.5 建议 Java 8/11，1.20+ 建议 Java 17/21。");
        }
        if (all.contains("accessdeniedexception")) {
            suggestions.add("文件权限不足：把游戏目录移到非系统盘，或以有写权限的账户运行。");
        }
        if (suggestions.isEmpty()) {
            suggestions.add("查看第一条异常下方的 at ... 调用栈，它通常指向具体模组；也可把日志发到模组作者 issue 区。");
        }
        return suggestions;
    }

    public static void applyHighlight(JTextPane pane, Report report) {
        StyledDocument document = pane.getStyledDocument();
        pane.setText("");
        if (report == null) return;

        SimpleAttributeSet normal = new SimpleAttributeSet();
        StyleConstants.setForeground(normal, new Color(55, 65, 81));
        SimpleAttributeSet exception = new SimpleAttributeSet();
        StyleConstants.setForeground(exception, new Color(185, 28, 28));
        StyleConstants.setBold(exception, true);
        SimpleAttributeSet caused = new SimpleAttributeSet();
        StyleConstants.setForeground(caused, new Color(180, 83, 9));
        StyleConstants.setBold(caused, true);
        SimpleAttributeSet frame = new SimpleAttributeSet();
        StyleConstants.setForeground(frame, new Color(107, 114, 128));

        String[] allLines = report.raw.split("\\R", -1);
        int start = Math.max(0, allLines.length - 5000);
        try {
            if (start > 0) {
                document.insertString(document.getLength(),
                        "... 日志过长，仅显示最后 5000 行 ...\n\n", normal);
            }
            for (int i = start; i < allLines.length; i++) {
                String line = allLines[i];
                String clean = cleanLine(line);
                SimpleAttributeSet style = normal;
                if (EXCEPTION.matcher(clean).matches() || clean.startsWith("Caused by:")) {
                    style = clean.startsWith("Caused by:") ? caused : exception;
                } else if (line.trim().startsWith("at ")) {
                    style = frame;
                }
                document.insertString(document.getLength(), line + "\n", style);
            }
        } catch (BadLocationException ignored) {
        }
        pane.setCaretPosition(0);
    }

    public static String toPlainText(Report report) {
        if (report == null) return "";
        StringBuilder out = new StringBuilder();
        out.append("日志来源: ").append(report.source == null ? "未找到" : report.source).append("\n\n");
        out.append(report.summary).append("\n\n");
        for (int i = 0; i < report.issues.size(); i++) {
            Issue issue = report.issues.get(i);
            out.append(i + 1).append(". ").append(issue.title()).append('\n');
            for (String frame : issue.frames) out.append("   ").append(frame).append('\n');
            out.append('\n');
        }
        out.append("建议:\n");
        for (String suggestion : report.suggestions) out.append("• ").append(suggestion).append('\n');
        return out.toString();
    }
}
