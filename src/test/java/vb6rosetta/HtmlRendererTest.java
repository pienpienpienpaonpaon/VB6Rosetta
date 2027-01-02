package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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

    @Test
    void rendersMdiMenusFontsMnemonicsAndStaticOcxPreviews(@TempDir Path directory)
            throws IOException {
        String html =
                render(
                        """
                Begin VB.MDIForm Main
                    BeginProperty Font
                        Name = "Arial"
                        Size = 11.25
                    EndProperty
                    Begin VB.Menu File
                        Caption = "&File"
                        Begin VB.Menu Exit
                            Caption = "E&xit"
                        End
                    End
                    Begin VB.CommandButton Submit
                        Caption = "照会 &検索 && 保存"
                        Left = 150
                        Width = 600
                        Height = 330
                        BeginProperty Font
                            Name = "ＭＳ Ｐゴシック"
                            Weight = 700
                            Underline = -1
                        EndProperty
                    End
                    Begin MSComCtl2.DTPicker Date1
                        Left = 1450
                        CurrentDate = 45292
                    End
                    Begin MSComctlLib.StatusBar Status1
                        Left = 0
                        BeginProperty Panels
                            BeginProperty Panel1
                                TextSave = "Ready <Next>"
                            EndProperty
                        EndProperty
                    End
                    Begin MSComctlLib.Toolbar Toolbar1
                        Left = 0
                        BeginProperty Buttons
                            BeginProperty Button1
                                Caption = "&Save"
                                Enabled = 0
                            EndProperty
                        EndProperty
                    End
                    Begin MSAdodcLib.Adodc Records
                        Left = 0
                    End
                    Begin VB.TextBox Bound
                        Left = 450
                        DataField = "Name"
                        DataSource = "Records"
                    End
                End
                """,
                        directory);

        assertTrue(html.contains("<summary accesskey=\"F\"><u>F</u>ile</summary>"));
        assertTrue(html.contains("<button type=\"button\" accesskey=\"x\">E<u>x</u>it</button>"));
        assertTrue(
                html.contains(
                        "font-family:&#39;Arial&#39;, Meiryo, sans-serif;font-size:11.25pt;"));
        assertTrue(html.contains("width:40.000px;height:22.000px;font-family:&#39;ＭＳ Ｐゴシック&#39;"));
        assertTrue(html.contains("font-weight:700;--vb-underline:underline;"));
        assertTrue(html.contains("accesskey=\"検\">照会 <u>検</u>索 &amp; 保存</button>"));
        assertTrue(
                html.contains("type=\"date\" aria-label=\"Date1\" value=\"2024-01-01\" readonly"));
        assertTrue(html.contains("<span class=\"status-bar-field\">Ready &lt;Next&gt;</span>"));
        assertTrue(html.contains("accesskey=\"S\" disabled><u>S</u>ave</button>"));
        assertTrue(html.contains("class=\"vb-ado\" aria-label=\"Records\""));
        assertTrue(html.contains("Records / Name (L"));
    }

    @Test
    void preservesTabStatesInTheMarkupForTabSwitching(@TempDir Path directory) throws IOException {
        String html =
                render(
                        """
                Begin VB.Form Sample
                    Begin TabDlg.SSTab Pages
                        Left = 0
                        Width = 5000
                        Tabs = 3
                        TabCaption(1) = "&Next"
                        TabCaption(2) = "Blocked"
                        TabEnabled(2) = 0
                        Tab(1).ControlEnabled = 0
                        Tab(1).Control(0) = "Locked"
                        Tab(1).Control(0).Enabled = 0
                        Tab(1).Control(1) = "Available"
                        Begin VB.TextBox Locked
                            Left = -74760
                        End
                        Begin VB.TextBox Available
                            Left = -74520
                        End
                    End
                End
                """,
                        directory);

        assertTrue(html.contains("tabindex=\"-1\" accesskey=\"N\"><u>N</u>ext</button>"));
        assertTrue(html.contains("tabindex=\"-1\" disabled>Blocked</button>"));
        assertTrue(
                html.contains(
                        "id=\"screen-2-panel-1\" aria-labelledby=\"screen-2-tab-1\" hidden>"));
        assertTrue(html.contains("data-control=\"Locked\" style=\"left:16.000px;\""));
        assertTrue(html.contains("aria-label=\"Locked\" value=\"\" readonly disabled>"));
        assertTrue(html.contains("aria-label=\"Available\" value=\"\" readonly>"));
    }

    @Test
    void escapesScreenDataInTextAndAttributes(@TempDir Path directory) throws IOException {
        String form =
                """
                Begin VB.Form Sample
                    Caption = "<Sample> & ""quoted""\"
                    BeginProperty Font
                        Name = "A'; color: red; <B>"
                    EndProperty
                    Begin VB.CommandButton Submit
                        Left = 0
                        Caption = "<b>&Run</b>"
                    End
                    Begin VB.TextBox Input
                        Left = 120
                        Text = \""" onfocus=""bad <tag> &"
                    End
                End
                """;
        var meta =
                new ScreenIr.Meta(
                        "<inputs>.frm",
                        List.of(new ScreenIr.Warning(2, "<target>", "<message> & more")));
        var parsed = new FormParser().parse(form.lines().toList(), meta.sourceFile());
        Path output = directory.resolve("sample.html");
        new HtmlRenderer().write(new ScreenIr(meta, parsed.form(), parsed.controls()), output);

        String html = Files.readString(output);
        assertTrue(html.contains("<h1>&lt;Sample&gt; &amp; &quot;quoted&quot;</h1>"));
        assertTrue(html.contains("<p class=\"source\">&lt;inputs&gt;.frm</p>"));
        assertTrue(html.contains("font-family:&#39;A\\27 ; color: red; &lt;B&gt;&#39;"));
        assertTrue(html.contains("accesskey=\"R\">&lt;b&gt;<u>R</u>un&lt;/b&gt;"));
        assertTrue(html.contains("value=\"&quot; onfocus=&quot;bad &lt;tag&gt; &amp;\" readonly"));
        assertTrue(html.contains("<li>L2 &lt;target&gt; — &lt;message&gt; &amp; more</li>"));
    }

    @Test
    void decodesEscapedAmpersandsAndPreservesWhitespaceAmpersands() {
        assertEquals(new VbCaption("A & B & C &", null, -1), VbCaption.parse("A & B && C &"));
        assertEquals(new VbCaption("未登録", "登", 1), VbCaption.parse("未&登録"));
    }

    @Test
    void rendersBreadcrumbsAndRelatedLinksWithEscaping(@TempDir Path directory) throws IOException {
        ScreenIr ir =
                new FormParser()
                        .parse(
                                List.of("Begin VB.Form Demo", "Caption = \"Demo\"", "End"),
                                "Demo.frm");
        Path output = directory.resolve("demo.html");
        new HtmlRenderer()
                .write(
                        ir,
                        output,
                        List.of(
                                DocumentViewerRenderer.Breadcrumb.link("Proj <1>", "../index.html"),
                                DocumentViewerRenderer.Breadcrumb.current("Demo & <画面>")),
                        List.of(
                                new DocumentViewerRenderer.NavLink(
                                        "画面遷移図", "../index.html#diagram")));

        String html = Files.readString(output);
        assertTrue(html.contains("aria-label=\"パンくずリスト\""));
        assertTrue(html.contains("<a href=\"../index.html\">Proj &lt;1&gt;</a>"));
        assertTrue(html.contains("<span aria-current=\"page\">Demo &amp; &lt;画面&gt;</span>"));
        assertTrue(html.contains("<a href=\"../index.html#diagram\">画面遷移図</a>"));
    }

    @Test
    void rendersPreviewScalingToolbarAndStage(@TempDir Path directory) throws IOException {
        String form =
                """
                Begin VB.Form Scaled
                    ClientWidth = -1
                    ClientHeight = 0
                    Begin VB.TextBox Wide
                        Left = 4050
                        Top = 1800
                        Width = 1500
                        Height = 300
                    End
                End
                """;

        String html = render(form, directory);

        assertTrue(html.contains("class=\"preview-shell\" id=\"screen-preview\""));
        assertTrue(html.contains("id=\"preview-fit-width\""));
        assertTrue(html.contains("id=\"preview-fit-screen\""));
        assertTrue(html.contains("id=\"preview-actual-size\""));
        assertTrue(html.contains("id=\"preview-zoom-out\""));
        assertTrue(html.contains("id=\"preview-zoom-in\""));
        assertTrue(html.contains("id=\"preview-zoom-label\""));
        assertTrue(html.contains("id=\"preview-stage\""));
        assertTrue(html.contains("../assets/preview.js"));
        assertTrue(html.contains("370 × 140 px"));
    }

    @Test
    void omitsFrameTitleWhenCaptionIsAbsentOrEmpty(@TempDir Path directory) throws IOException {
        String form =
                """
                Begin VB.Form Frames
                    Begin VB.Frame frNoCaption
                        Left = 0
                        Top = 0
                        Width = 1500
                        Height = 900
                    End
                    Begin VB.Frame frEmptyCaption
                        Caption = ""
                        Left = 0
                        Top = 1000
                        Width = 1500
                        Height = 900
                    End
                    Begin VB.Frame frWithCaption
                        Caption = "Details"
                        Left = 0
                        Top = 2000
                        Width = 1500
                        Height = 900
                    End
                End
                """;
        String html = render(form, directory);
        assertFalse(html.contains("frame-title\">frNoCaption"));
        assertFalse(html.contains("frame-title\"></span>"));
        assertTrue(html.contains("<span class=\"frame-title\">Details</span>"));
    }

    @Test
    void linksItemRowsBindingsAndWarningsWhenSourceViewerHrefIsProvided(@TempDir Path directory)
            throws IOException {
        String form =
                """
                Begin VB.Form Demo
                    Begin MSAdodcLib.Adodc Records
                        Left = 0
                    End
                    Begin VB.TextBox Bound
                        Left = 450
                        DataField = "Name"
                        DataSource = "Records"
                    End
                    Begin Custom.UnknownWidget Extra
                        Left = 900
                    End
                End
                """;
        ScreenIr ir = new FormParser().parse(form.lines().toList(), "Demo.frm");
        Path withLinks = directory.resolve("linked.html");
        new HtmlRenderer().write(ir, withLinks, List.of(), List.of(), "../source/Demo.frm.html");

        String linkedHtml = Files.readString(withLinks);
        assertTrue(
                linkedHtml.contains(
                        "<a class=\"source-line-link\" href=\"../source/Demo.frm.html#L5-L9\""
                                + " title=\"元ソース L5–L9 を開く\">L5</a>"));
        assertTrue(
                linkedHtml.contains(
                        "Records / Name (<a class=\"source-line-link\""
                                + " href=\"../source/Demo.frm.html#L2\">L2</a>)"));
        assertTrue(
                linkedHtml.contains(
                        "<li><a class=\"source-line-link\""
                                + " href=\"../source/Demo.frm.html#L10\">L10</a> Extra"));

        Path plain = directory.resolve("plain.html");
        new HtmlRenderer().write(ir, plain);
        String plainHtml = Files.readString(plain);
        assertFalse(plainHtml.contains("source-line-link"));
        assertTrue(plainHtml.contains("<td>L5</td>"));
        assertTrue(plainHtml.contains("Records / Name (L2)"));
        assertTrue(plainHtml.contains("<li>L10 Extra"));
    }

    private static String render(String form, Path directory) throws IOException {
        ScreenIr ir = new FormParser().parse(form.lines().toList(), "inputs.frm");
        Path output = directory.resolve("inputs.html");
        new HtmlRenderer().write(ir, output);
        return Files.readString(output);
    }
}
