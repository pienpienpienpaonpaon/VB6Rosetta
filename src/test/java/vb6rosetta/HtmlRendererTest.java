package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HtmlRendererTest {
    @Test
    void rendersControlStatesAndOmitsPasswordValues(@TempDir Path directory) throws IOException {
        String form =
                """
                Begin VB.Form Inputs
                    ClientWidth = -1
                    ClientHeight = 0
                    Begin VB.TextBox Password
                        Left = 4050
                        Top = 1800
                        Width = 1500
                        Height = 300
                        PasswordChar = "*"
                        Text = "sample password"
                    End
                    Begin VB.TextBox Notes
                        Top = 120
                        MultiLine = -1
                        Enabled = 0
                        Text = "one < two"
                    End
                    Begin VB.CommandButton Submit
                        Left = 120
                        Caption = "Send"
                        Enabled = 0
                        Visible = 0
                    End
                    Begin VB.CheckBox Agree
                        Left = 120
                        Value = 1
                    End
                    Begin VB.OptionButton Choice
                        Left = 120
                        Value = -1
                    End
                    Begin VB.ComboBox Choices
                        Left = 120
                        Text = "A & B"
                    End
                    Begin VB.Label Unpositioned
                        Caption = "Listed only"
                    End
                End
                """;

        String html = render(form, directory);

        assertTrue(html.contains("style=\"width:370.000px\""));
        assertTrue(html.contains("style=\"height:140.000px\""));
        assertTrue(html.contains("type=\"password\" aria-label=\"Password\" value=\"\" readonly"));
        assertFalse(html.contains("sample password"));
        assertTrue(
                html.contains(
                        "<textarea aria-label=\"Notes\" readonly disabled>one &lt; two</textarea>"));
        assertTrue(html.contains("class=\"vb-control vb-invisible\" data-control=\"Submit\""));
        assertTrue(html.contains("<button type=\"button\" disabled>Send</button>"));
        assertTrue(html.contains("type=\"checkbox\""));
        assertTrue(html.contains(" checked><label for=\"screen-24\">Agree</label>"));
        assertTrue(html.contains("name=\"options-root\" checked"));
        assertTrue(html.contains("<select aria-label=\"Choices\"><option>A &amp; B</option>"));
        assertFalse(html.contains("data-control=\"Unpositioned\""));
        assertTrue(html.contains("<th scope=\"row\">Unpositioned</th>"));
        assertTrue(html.contains("<p>警告なし</p>"));
    }

    private static String render(String form, Path directory) throws IOException {
        ScreenIr ir = new FormParser().parse(form.lines().toList(), "inputs.frm");
        Path output = directory.resolve("inputs.html");
        new HtmlRenderer().write(ir, output);
        return Files.readString(output);
    }
}
