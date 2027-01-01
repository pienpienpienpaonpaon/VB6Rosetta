package vb6rosetta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

class XamlRendererTest {
    private static final String XAML = "http://schemas.microsoft.com/winfx/2006/xaml";

    @Test
    void retainsDesignerCoordinatesAndTabMembership(@TempDir Path directory) throws Exception {
        String form =
                """
                Begin VB.Form Layout
                    ScaleMode = %d
                    ScaleWidth = 400
                    ClientWidth = 6000
                    ClientHeight = 4500
                    Begin VB.Frame grp
                        Caption = "&Group"
                        Left = 16
                        Top = -15
                        Width = 5800
                        Height = 4300
                        Begin TabDlg.SSTab tabs
                            Left = 150
                            Top = 300
                            Width = 4500
                            Height = 3600
                            Tabs = 2
                            Tab = 1
                            TabCaption(0) = "&Data"
                            TabCaption(1) = "O&ther"
                            TabEnabled(0) = 0
                            Tab(0).Control(0) = "txtItem(0)"
                            Tab(1).Control(0) = "txtItem_0"
                            Tab(1).Control(0).Enabled = 0
                            Begin VB.TextBox txtItem
                                Index = 0
                                Left = -74850
                                Top = 450
                                Width = 1500
                                Height = 300
                                TabIndex = 4
                            End
                            Begin VB.TextBox txtItem_0
                                Left = 300
                                Top = 750
                            End
                            Begin VB.Label orphan
                                Left = 0
                                Top = 900
                                Caption = "Orphan"
                            End
                        End
                    End
                End
                """;

        for (int scaleMode : List.of(0, 3)) {
            Path output = directory.resolve("Layout" + scaleMode + ".xaml");
            var notes = XamlRenderer.render(parse(form.formatted(scaleMode)), output);
            Document xml = readXml(output);
            var frame = named(xml, "grp");
            assertEquals("GroupBox", frame.getLocalName());
            assertEquals(16 / 15.0, Double.parseDouble(frame.getAttribute("Canvas.Left")));
            assertEquals("-1", frame.getAttribute("Canvas.Top"));
            assertEquals("_Group", frame.getAttribute("Header"));
            var tabs = named(xml, "tabs");
            assertEquals("TabControl", tabs.getLocalName());
            assertEquals("1", tabs.getAttribute("SelectedIndex"));
            assertEquals("10", tabs.getAttribute("Canvas.Left"));
            assertEquals("20", tabs.getAttribute("Canvas.Top"));
            var disabledPage = (Element) tabs.getElementsByTagName("TabItem").item(0);
            assertEquals("_Data", disabledPage.getAttribute("Header"));
            assertEquals("False", disabledPage.getAttribute("IsEnabled"));
            var array = named(xml, "txtItem_0");
            assertEquals("Index:0", array.getAttribute("Tag"));
            assertEquals("4", array.getAttribute("TabIndex"));
            assertEquals("10", array.getAttribute("Canvas.Left"));
            assertEquals("30", array.getAttribute("Canvas.Top"));
            assertEquals("False", named(xml, "txtItem_0_2").getAttribute("IsEnabled"));
            assertEquals(
                    "所属未解決",
                    ((Element) named(xml, "orphan").getParentNode().getParentNode())
                            .getAttribute("Header"));
            assertTrue(Files.readString(output).contains("VB6: txtItem(0)"));
            assertTrue(notes.stream().anyMatch(note -> note.detail().contains("所属未解決")));
        }
    }

    @Test
    void writesSafeLiteralsAndPasswordBox(@TempDir Path directory) throws Exception {
        String source =
                """
                Begin VB.Form 42Login
                    Caption = "{Untrusted <title> & ""quote""}"
                    ClientWidth = 0
                    BeginProperty Font
                        Name = "MS UI Gothic"
                        Size = 9
                        Weight = 700
                        Italic = -1
                    EndProperty
                    Begin VB.Label &Label
                        Caption = "&& &U_name & memo"
                        TabIndex = 0
                    End
                    Begin VB.TextBox Password
                        Left = 4050
                        Top = 1800
                        Width = 1500
                        Height = 300
                        TabIndex = 1
                        PasswordChar = "{"
                        Text = "hidden test value"
                        MaxLength = 24
                    End
                    Begin VB.TextBox メモ
                        Text = "{Binding UserText}"
                        MultiLine = -1
                        Locked = -1
                        Enabled = 0
                        Visible = 0
                        TabStop = 0
                    End
                    Begin VB.CommandButton submit
                        Caption = "&OK 🧪"
                        Default = -1
                        Cancel = -1
                    End
                    Begin VB.CheckBox mixed
                        Caption = "&Choice"
                        Value = 2
                    End
                    Begin VB.OptionButton selected
                        Value = -1
                    End
                End
                """;
        Path output = directory.resolve("Login.xaml");
        var notes = XamlRenderer.render(parse(source), output);
        Document xml = readXml(output);
        Element window = named(xml, "_42Login");
        assertEquals("{}{Untrusted <title> & \"quote\"}", window.getAttribute("Title"));
        assertEquals("MS UI Gothic", window.getAttribute("FontFamily"));
        assertEquals("12.0", window.getAttribute("FontSize"));
        assertEquals("Bold", window.getAttribute("FontWeight"));
        assertEquals("Italic", window.getAttribute("FontStyle"));
        Element label = named(xml, "_Label");
        assertEquals("& _U__name & memo", label.getAttribute("Content"));
        assertEquals("{Binding ElementName=Password}", label.getAttribute("Target"));
        Element password = named(xml, "Password");
        assertEquals("PasswordBox", password.getLocalName());
        assertEquals("{}{", password.getAttribute("PasswordChar"));
        assertEquals("24", password.getAttribute("MaxLength"));
        String xaml = Files.readString(output);
        assertFalse(xaml.contains("hidden test value"));
        assertEquals("370", ((Element) password.getParentNode()).getAttribute("Width"));
        assertEquals("140", ((Element) password.getParentNode()).getAttribute("Height"));
        Element memo = named(xml, "メモ");
        assertEquals("{}{Binding UserText}", memo.getAttribute("Text"));
        assertEquals("True", memo.getAttribute("AcceptsReturn"));
        assertEquals("True", memo.getAttribute("IsReadOnly"));
        assertEquals("False", memo.getAttribute("IsTabStop"));
        assertEquals("False", memo.getAttribute("IsEnabled"));
        assertEquals("Hidden", memo.getAttribute("Visibility"));
        assertEquals("_OK 🧪", named(xml, "submit").getAttribute("Content"));
        assertEquals("True", named(xml, "submit").getAttribute("IsDefault"));
        assertEquals("True", named(xml, "submit").getAttribute("IsCancel"));
        assertEquals("{x:Null}", named(xml, "mixed").getAttribute("IsChecked"));
        assertEquals("True", named(xml, "selected").getAttribute("IsChecked"));
        Path report = directory.resolve("xaml_migration_report.md");
        XamlRenderer.writeMigrationReport(report, notes);
        assertTrue(Files.readString(report).contains("移植課題は検出されませんでした。"));
    }

    @Test
    void reportsLegacyControlsAndResourcesAndKeepsMdiMenu(@TempDir Path directory)
            throws Exception {
        String source =
                """
                Begin VB.MDIForm Main
                    Icon = "Main.frx":0000
                    Begin VB.Menu mnuFile
                        Caption = "&File"
                        Begin VB.Menu mnuSave
                            Caption = "&Save"
                            Checked = -1
                            Enabled = 0
                        End
                        Begin VB.Menu mnuSep
                            Caption = "-"
                            Visible = 0
                        End
                    End
                    Begin MSFlexGridLib.MSFlexGrid records
                        Left = 15
                        Width = -1
                        DataSource = "ado"
                        DataField = "name"
                    End
                    Begin VB.Timer refresh
                        Left = 150
                    End
                    Begin Vendor--.Widget unknown
                        Left = 30
                        TabIndex = 3
                        TabStop = 0
                    End
                    Begin VB.Image Picture
                        Picture = "missing.frx":00AB
                    End
                    Begin VB.ListBox options
                        List = "Main.frx":0020
                        MultiSelect = 2
                    End
                    Begin VB.ComboBox editable
                        Text = "A & B"
                    End
                    Begin VB.ComboBox fixed
                        Style = 2
                        Text = "One"
                    End
                    Begin VB.ComboBox emptyList
                        Style = 2
                    End
                    Begin VB.PictureBox pane
                        Begin VB.VScrollBar scroller
                        End
                        Begin VB.HScrollBar horizontal
                        End
                    End
                    Begin MSComCtl2.DTPicker date
                    End
                    Begin MSComctlLib.StatusBar status
                    End
                    Begin MSComctlLib.Toolbar tools
                    End
                    Begin MSAdodcLib.Adodc ado
                    End
                End
                """;
        Files.write(directory.resolve("Main.frx"), new byte[] {0});
        ScreenIr screen =
                new FormParser()
                        .parse(source.lines().toList(), "Main.frm", directory.resolve("Main.frm"))
                        .screen();
        Path output = directory.resolve("Main.xaml");
        var notes = XamlRenderer.render(screen, output);
        Document xml = readXml(output);
        assertEquals("_File", named(xml, "mnuFile").getAttribute("Header"));
        assertEquals("False", named(xml, "mnuSave").getAttribute("IsEnabled"));
        assertEquals("True", named(xml, "mnuSave").getAttribute("IsChecked"));
        assertEquals("Separator", named(xml, "mnuSep").getLocalName());
        assertEquals("Hidden", named(xml, "mnuSep").getAttribute("Visibility"));
        assertEquals("DataGrid", named(xml, "records").getLocalName());
        assertEquals("0", named(xml, "records").getAttribute("Width"));
        assertEquals("Border", named(xml, "unknown").getLocalName());
        assertEquals("3", named(xml, "unknown").getAttribute("KeyboardNavigation.TabIndex"));
        assertEquals("False", named(xml, "unknown").getAttribute("KeyboardNavigation.IsTabStop"));
        assertEquals("Extended", named(xml, "options").getAttribute("SelectionMode"));
        assertEquals("A & B", named(xml, "editable").getAttribute("Text"));
        assertEquals("0", named(xml, "fixed").getAttribute("SelectedIndex"));
        assertEquals("Vertical", named(xml, "scroller").getAttribute("Orientation"));
        assertEquals("Horizontal", named(xml, "horizontal").getAttribute("Orientation"));
        assertEquals("DatePicker", named(xml, "date").getLocalName());
        assertEquals("StatusBar", named(xml, "status").getLocalName());
        assertEquals("ToolBar", named(xml, "tools").getLocalName());
        assertTrue(Files.readString(output).contains("<!-- TODO: Picture"));
        assertTrue(
                notes.stream()
                        .anyMatch(
                                note ->
                                        note.detail()
                                                .contains(
                                                        "L2 icon .frx 参照 Main.frx:0000（参照ファイルあり）")));
        assertTrue(notes.stream().anyMatch(note -> note.detail().contains("参照ファイル欠落")));
        assertTrue(notes.stream().anyMatch(note -> note.detail().contains("DispatcherTimer")));
        assertTrue(
                notes.stream().anyMatch(note -> note.detail().contains("DataField=name（参照先 ado）")));
        Path report = directory.resolve("xaml_migration_report.md");
        XamlRenderer.writeMigrationReport(report, notes);
        assertTrue(Files.readString(report).contains("| Main | records |"));
    }

    @Test
    void preservesFocusOrderAndKeepsUnavailableAssetsInNotes(@TempDir Path directory)
            throws Exception {
        String source =
                """
                Begin VB.Form Child
                    MDIChild = -1
                    Begin VB.Label prompt
                        Caption = "&入力"
                        TabIndex = 1
                    End
                    Begin VB.CommandButton earlier
                        TabIndex = 0
                    End
                    Begin VB.TextBox hidden
                        TabIndex = 2
                        Visible = 0
                    End
                    Begin VB.TextBox skip
                        TabIndex = 3
                        TabStop = 0
                    End
                    Begin VB.PictureBox container
                        TabIndex = 4
                        BeginProperty Font
                            Name = "file:///missing#Font"
                            Size = 13000
                            Weight = 400
                            Italic = 0
                        EndProperty
                        Begin VB.OptionButton draft
                            Value = 0
                        End
                    End
                    Begin VB.TextBox edit
                        TabIndex = 5
                        MaxLength = -1
                        Text = "Editor.frx":0000
                        DataSource = "missing"
                        DataField = "[value]|<name>"
                    End
                    Begin VB.TextBox password
                        PasswordChar = "**"
                        Text = "private value"
                    End
                    Begin VB.Label literalUnderscore
                        Caption = "&_"
                    End
                    Begin VB.Label invalidCharacters
                        Caption = "before%safter"
                    End
                    Begin VB.CheckBox selected
                        Value = 1
                    End
                    Begin VB.ListBox list
                        MultiSelect = 1
                    End
                    Begin VB.Menu toggle
                        Caption = "&Toggle"
                        Index = 1
                        Checked = 0
                    End
                End
                """
                        .formatted(Character.toString(1));
        Path output = directory.resolve("Child.xaml");
        var notes = XamlRenderer.render(parse(source), output);
        Document xml = readXml(output);
        assertEquals("{Binding ElementName=edit}", named(xml, "prompt").getAttribute("Target"));
        assertEquals("_入力", named(xml, "prompt").getAttribute("Content"));
        Element editor = named(xml, "edit");
        assertEquals("", editor.getAttribute("Text"));
        assertFalse(editor.hasAttribute("MaxLength"));
        Element container = named(xml, "container");
        assertFalse(container.hasAttribute("TextElement.FontFamily"));
        assertFalse(container.hasAttribute("TextElement.FontSize"));
        assertEquals("Normal", container.getAttribute("TextElement.FontWeight"));
        assertEquals("Normal", container.getAttribute("TextElement.FontStyle"));
        assertEquals("Children_container", named(xml, "draft").getAttribute("GroupName"));
        assertEquals("PasswordBox", named(xml, "password").getLocalName());
        assertFalse(named(xml, "password").hasAttribute("PasswordChar"));
        assertFalse(Files.readString(output).contains("private value"));
        assertEquals("__", named(xml, "literalUnderscore").getAttribute("Content"));
        assertEquals("before\uFFFDafter", named(xml, "invalidCharacters").getAttribute("Content"));
        assertEquals("True", named(xml, "selected").getAttribute("IsChecked"));
        assertEquals("Multiple", named(xml, "list").getAttribute("SelectionMode"));
        assertEquals("False", named(xml, "toggle_1").getAttribute("IsChecked"));
        assertTrue(notes.stream().anyMatch(note -> note.detail().contains("ファイル存在未確認")));
        assertTrue(notes.stream().anyMatch(note -> note.detail().contains("参照先未解決")));
        assertTrue(notes.stream().anyMatch(note -> note.detail().contains("MDI の親子ウィンドウ")));
        Path report = directory.resolve("xaml_migration_report.md");
        XamlRenderer.writeMigrationReport(report, notes);
        assertTrue(Files.readString(report).contains("&#91;value&#93;&#124;&lt;name&gt;"));
    }

    @Test
    void rendersUserControlRootAndLinksProjectUserControlsInForms(@TempDir Path directory)
            throws Exception {
        Files.write(directory.resolve("ucNumbersPad.ctx"), new byte[] {0});
        String ctlSource =
                """
                Begin VB.UserControl ucNumbersPad
                    ClientWidth = 3000
                    ClientHeight = 1500
                    ToolboxBitmap = "ucNumbersPad.ctx":0000
                    Begin VB.TextBox txtAmount
                        Left = 150
                        Top = 150
                        Width = 1200
                        Height = 450
                    End
                End
                """;
        ScreenIr ctlScreen =
                new FormParser()
                        .parse(
                                ctlSource.lines().toList(),
                                "ucNumbersPad.ctl",
                                directory.resolve("ucNumbersPad.ctl"))
                        .screen();
        Path ctlOutput = directory.resolve("ucNumbersPad.xaml");
        var ctlNotes = XamlRenderer.render(ctlScreen, ctlOutput);
        Document ctlXml = readXml(ctlOutput);
        Element root = ctlXml.getDocumentElement();
        assertEquals("UserControl", root.getLocalName());
        assertFalse(root.hasAttribute("Title"));
        assertFalse(root.hasAttribute("SizeToContent"));
        String ctlText = Files.readString(ctlOutput);
        assertTrue(ctlText.contains("<UserControl.Resources>"), ctlText);
        assertFalse(ctlText.contains("<Window.Resources>"), ctlText);
        assertTrue(
                ctlNotes.stream()
                        .anyMatch(note -> note.detail().contains(".ctx 参照 ucNumbersPad.ctx:0000")));

        String formSource =
                """
                Begin VB.Form frmSales
                    ClientWidth = 6000
                    ClientHeight = 4500
                    Begin TailwindPOS.ucNumbersPad ucNumericKeyPad
                        Left = 300
                        Top = 300
                        Width = 3000
                        Height = 1500
                    End
                End
                """;
        Path formOutput = directory.resolve("frmSales.xaml");
        var formNotes =
                XamlRenderer.render(
                        parse(formSource),
                        formOutput,
                        Map.of("ucNumbersPad", "xaml/ucNumbersPad.xaml"));
        String formText = Files.readString(formOutput);
        assertTrue(
                formText.contains(
                        "プロジェクト内 UserControl TailwindPOS.ucNumbersPad（xaml/ucNumbersPad.xaml 参照）"),
                formText);
        assertTrue(
                formNotes.stream()
                        .anyMatch(
                                note ->
                                        note.detail()
                                                .contains(
                                                        "プロジェクト内 UserControl TailwindPOS.ucNumbersPad（xaml/ucNumbersPad.xaml 参照）")));
        assertFalse(formNotes.stream().anyMatch(note -> note.detail().contains("未対応のコントロール")));
    }

    @Test
    void omitsFrameHeaderWhenCaptionIsAbsentOrEmpty(@TempDir Path directory) throws Exception {
        String source =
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
                        Caption = "&Details"
                        Left = 0
                        Top = 2000
                        Width = 1500
                        Height = 900
                    End
                End
                """;
        Path output = directory.resolve("Frames.xaml");
        XamlRenderer.render(parse(source), output);
        Document xml = readXml(output);
        assertFalse(named(xml, "frNoCaption").hasAttribute("Header"));
        assertFalse(named(xml, "frEmptyCaption").hasAttribute("Header"));
        assertEquals("_Details", named(xml, "frWithCaption").getAttribute("Header"));
    }

    private static ScreenIr parse(String source) {
        return new FormParser().parse(source.lines().toList(), "sample.frm");
    }

    private static Document readXml(Path path) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return factory.newDocumentBuilder().parse(path.toFile());
    }

    private static Element named(Document xml, String name) {
        var elements = xml.getElementsByTagName("*");
        for (int index = 0; index < elements.getLength(); index++) {
            Element element = (Element) elements.item(index);
            if (name.equals(element.getAttributeNS(XAML, "Name"))) {
                return element;
            }
        }
        throw new AssertionError("Could not find x:Name=" + name);
    }
}
