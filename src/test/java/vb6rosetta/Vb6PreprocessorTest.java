package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Vb6PreprocessorTest {
    @Test
    void evaluatesConditionalDirectivesAndPreservesLineNumbers() {
        List<String> lines =
                List.of(
                        "Option Explicit",
                        "#Const FLAG = 1",
                        "#Const SKIP_IT = (FLAG <> 1)",
                        "#If VBA7 Then",
                        "Private Declare PtrSafe Sub ApiA Lib \"a\" ()",
                        "#ElseIf Win32 And _",
                        "    FLAG = 1 Then",
                        "Private Declare Sub ApiB Lib \"b\" ()",
                        "#Else",
                        "Private Declare Sub ApiC Lib \"c\" ()",
                        "#End If",
                        "#If CUSTOM_FLAG Then",
                        "#Const NESTED = 2",
                        "Dim x As Long",
                        "#If SKIP_IT Then",
                        "Dim hidden As Long",
                        "#End If",
                        "#ElseIf CUSTOM_FLAG = 0 Then",
                        "Dim y As Long",
                        "#End If",
                        "#If Win64 Then",
                        "#Const IGNORED = 1",
                        "#End If",
                        "Dim after As Long");
        List<String> result = Vb6Preprocessor.preprocess(lines, Map.of("custom_flag", -1L));
        assertEquals(lines.size(), result.size());
        assertEquals("Option Explicit", result.get(0));
        assertEquals("", result.get(1));
        assertEquals("", result.get(2));
        assertEquals("", result.get(4));
        assertEquals("Private Declare Sub ApiB Lib \"b\" ()", result.get(7));
        assertEquals("", result.get(9));
        assertEquals("Dim x As Long", result.get(13));
        assertEquals("", result.get(15));
        assertEquals("", result.get(18));
        assertEquals("", result.get(21));
        assertEquals("Dim after As Long", result.get(23));
    }

    @Test
    void evaluatesExpressionsWithVb6Operators() {
        Map<String, Long> env = Vb6Preprocessor.defaultEnvironment();
        env.put("flag", 2L);
        assertEquals(-1L, Vb6Preprocessor.evaluateExpression("1 = 1", env));
        assertEquals(0L, Vb6Preprocessor.evaluateExpression("1 <> 1", env));
        assertEquals(-1L, Vb6Preprocessor.evaluateExpression("1 < 2", env));
        assertEquals(-1L, Vb6Preprocessor.evaluateExpression("2 <= 2", env));
        assertEquals(-1L, Vb6Preprocessor.evaluateExpression("3 > 2", env));
        assertEquals(-1L, Vb6Preprocessor.evaluateExpression("3 >= 3", env));
        assertEquals(7L, Vb6Preprocessor.evaluateExpression("(1 + 2) * 3 - 4 / 2", env));
        assertEquals(-3L, Vb6Preprocessor.evaluateExpression("-(1 + +2)", env));
        assertEquals(16L, Vb6Preprocessor.evaluateExpression("&H10&", env));
        assertEquals(3L, Vb6Preprocessor.evaluateExpression("1 Or 2", env));
        assertEquals(3L, Vb6Preprocessor.evaluateExpression("1 Xor 2", env));
        assertEquals(2L, Vb6Preprocessor.evaluateExpression("3 And 2", env));
        assertEquals(0L, Vb6Preprocessor.evaluateExpression("Not True", env));
        assertEquals(0L, Vb6Preprocessor.evaluateExpression("UNDEFINED_CONST", env));
        assertEquals(2L, Vb6Preprocessor.evaluateExpression("FLAG", env));
        assertEquals(0L, Vb6Preprocessor.evaluateExpression("ORDER1", env));
        assertNull(Vb6Preprocessor.evaluateExpression("(1 + 2", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 / 0", env));
        assertNull(Vb6Preprocessor.evaluateExpression("&H", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 + ", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 Or", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 Xor", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 And", env));
        assertNull(Vb6Preprocessor.evaluateExpression("Not", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 =", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 -", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 *", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 /", env));
        assertNull(Vb6Preprocessor.evaluateExpression("1 2", env));
        assertNull(Vb6Preprocessor.evaluateExpression("99999999999999999999999", env));
        assertNull(Vb6Preprocessor.evaluateExpression("@", env));
        assertNull(Vb6Preprocessor.evaluateExpression("", env));
    }

    @Test
    void fallsBackToOriginalLinesForInvalidOrUnbalancedDirectives() {
        List<List<String>> cases =
                List.of(
                        List.of("#If True Then", "Dim a As Long"),
                        List.of("#Else", "Dim a As Long"),
                        List.of("#ElseIf True Then", "Dim a As Long"),
                        List.of("#End If"),
                        List.of("#If 1 + Then", "Dim a As Long", "#End If"),
                        List.of("#If False Then", "#ElseIf 1 + Then", "#End If"),
                        List.of("#Const BAD"),
                        List.of("#Const X = 1 +"),
                        List.of("#UnknownDirective"));
        for (List<String> input : cases) {
            assertEquals(input, Vb6Preprocessor.preprocess(input, Map.of()), input.toString());
        }
    }

    @Test
    void expandsMultiVariableNextWithoutTouchingOtherLines() {
        List<String> lines =
                List.of(
                        "    Next iRow, iCol ' nested",
                        "Next k%, j, i",
                        "Next i",
                        "Next a, \"not,id\"",
                        "MsgBox \"Next a, b\"",
                        "Next ,");
        assertEquals(
                List.of(
                        "    Next iRow: Next iCol ' nested",
                        "Next k%: Next j: Next i",
                        "Next i",
                        "Next a, \"not,id\"",
                        "MsgBox \"Next a, b\"",
                        "Next ,"),
                Vb6Preprocessor.preprocess(lines, Map.of()));
    }
}
