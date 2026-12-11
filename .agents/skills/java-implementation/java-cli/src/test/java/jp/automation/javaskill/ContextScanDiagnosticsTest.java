package jp.automation.javaskill;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** Focused regression checks, with optional original workflow files as independent inputs. */
public final class ContextScanDiagnosticsTest {
    private static int assertions;
    private ContextScanDiagnosticsTest() {}
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
        assertions++;
    }

    public static void main(String[] args) throws Exception {
        assertions = 0;
        check(CiJavaVersionSignal.supports(".github/workflows/ci.yml"), "workflow yml");
        check(CiJavaVersionSignal.supports(".github/workflows/ci.yaml"), "workflow yaml");
        check(!CiJavaVersionSignal.supports("docs/ci.yml"), "unrelated yaml");
        check(!CiJavaVersionSignal.supports(".gitlab-ci.yml"), "other CI unchanged");
        var hints = CiJavaVersionSignal.inspect(List.of(
                "  java-version: '21' # comment", "  java-version: 17", "  java-version: \"1.8\"",
                "  java-version: ${{ matrix.java }}", "  java-version: '${{matrix.java}}' # comment",
                "  java-version: ${{ inputs.java-version }}", "  java-version: 17.x", "  java-version: '21",
                "  java-version: |", "    17", "    21", "  # java-version: 26",
                "  run: |-", "    java-version: 99", "    java-version: ${{ matrix.java }}",
                "  java-version: 25", "  java: [ 8, 11, 17, 20 ]"));
        check(hints.size() == 10, "only declaration candidates, no block body or comments");
        check("21".equals(hints.get(0).version()), "quoted numeric");
        check("17".equals(hints.get(1).version()), "plain numeric");
        check("8".equals(hints.get(2).version()), "legacy normalization");
        check("ci_java_version_matrix_expression".equals(hints.get(3).method()) && hints.get(3).version() == null, "matrix unknown");
        check("ci_java_version_matrix_expression".equals(hints.get(4).method()) && hints.get(4).version() == null, "quoted matrix unknown");
        for (int i : List.of(5, 6, 7, 8)) {
            check("ci_java_version_unresolved".equals(hints.get(i).method()) && hints.get(i).version() == null, "unresolved declaration " + i);
        }
        check("25".equals(hints.get(15).version()), "resume after block");
        check(CiJavaVersionSignal.inspect(List.of("- run: >-", "    java-version: 99", "  java-version: '17'")).size() == 1, "sequence block body excluded");
        check(CiJavaVersionSignal.inspect(List.of("java-version: " + "1".repeat(4097))).isEmpty(), "bounded line");

        var budget = new ContextObservationBudget(2);
        check(budget.admit("pom.xml") && budget.admit("a/pom.xml"), "admission limit");
        check(!budget.truncated(), "limit exactly reached");
        check(!budget.admit("b/src/X.java"), "omitted b");
        check(!budget.admit("b/src/Y.java"), "omitted b again");
        check(!budget.admit("pom.xml"), "omitted root");
        var summary = budget.summary();
        check(budget.truncated(), "truncated");
        check(summary.get("hints_seen").equals(5L) && summary.get("hints_retained").equals(2), "total and retained");
        check(summary.get("hints_omitted").equals(3L) && summary.get("other_omitted_hints").equals(0L), "omitted counts");
        check(summary.get("omitted_scope_groups").equals(List.of(
                Map.of("path_group", "b", "omitted_hints", 2L), Map.of("path_group", ".", "omitted_hints", 1L))), "ranked groups and root");
        var many = new ContextObservationBudget(0);
        for (int i = 0; i < 25; i++) many.admit("group-" + i + "/pom.xml");
        var overflow = many.summary();
        check(((List<?>) overflow.get("omitted_scope_groups")).size() == 20, "bounded reported groups");
        check(overflow.get("hints_omitted").equals(25L) && overflow.get("other_omitted_hints").equals(5L), "overflow group accounting");
        System.out.println("PASS: ContextScanDiagnosticsTest assertions=" + assertions);

        // Arguments are pairs: file, independently expected declaration line and value/method.
        // Example: workflow.yml 25:matrix or workflow.yaml 32:11.
        if (args.length % 2 != 0) throw new IllegalArgumentException("expected file/line:value pairs");
        for (int i = 0; i < args.length; i += 2) {
            var actual = CiJavaVersionSignal.inspect(Files.readAllLines(Path.of(args[i])));
            String[] expected = args[i + 1].split(":", 2);
            int line = Integer.parseInt(expected[0]);
            var hint = actual.get(line - 1);
            if (hint == null || (expected[1].equals("matrix")
                    ? !hint.method().equals("ci_java_version_matrix_expression") || hint.version() != null
                    : !expected[1].equals(hint.version()))) throw new AssertionError("workflow expectation " + args[i + 1]);
            System.out.println("PASS: original workflow line=" + line + " method=" + hint.method() + " observed_version=" + hint.version());
        }
    }
}
