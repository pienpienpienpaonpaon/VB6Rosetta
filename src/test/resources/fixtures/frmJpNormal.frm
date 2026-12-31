VERSION 5.00
Object = "{BDC217C8-ED16-11CD-956C-0000C04E4C0A}#1.1#0"; "TABCTL32.OCX"
Object = "{6262D3A0-531B-11CF-91F6-C2863C385E30}#1.1#0"; "MSFLXGRD.OCX"
Begin VB.Form frmJpNormal
   Caption = "á@ áA áä Å` è§ïiè∆âÔ"
   ClientHeight = 3900
   ClientWidth = 6600
   ScaleMode = 1
   BeginProperty Font
      Name = "MS UI Gothic"
      Size = 9
      Charset = 128
      Weight = 400
      Underline = 0
      Italic = 0
      Strikethrough = 0
   EndProperty
   Begin VB.CommandButton cmdSearch
      Caption = "è⁄ç◊Çåüçı"
      Left = 240
      Top = 3300
      Width = 600
      Height = 330
      TabIndex = 0
   End
   Begin TabDlg.SSTab tabItems
      Left = 180
      Top = 180
      Width = 6180
      Height = 2880
      Tabs = 2
      Tab = 0
      TabsPerRow = 2
      TabHeight = 520
      TabCaption(0) = "åüçıèåè"
      Tab(0).ControlEnabled = -1
      Tab(0).Control(0) = "lblItem"
      Tab(0).Control(0).Enabled = 0
      Tab(0).Control(1) = "txtItem(0)"
      Tab(0).Control(1).Enabled = 0
      Tab(0).Control(2) = "txtItem(1)"
      Tab(0).Control(2).Enabled = 0
      Tab(0).ControlCount = 3
      TabCaption(1) = "è∆âÔñæç◊"
      Tab(1).ControlEnabled = 0
      Tab(1).Control(0) = "grdDetail"
      Tab(1).ControlCount = 1
      Begin VB.Label lblItem
         Caption = "è§ïiÉRÅ[Éh Å` á@ áA"
         Left = 240
         Top = 600
         Width = 1860
         Height = 300
         BeginProperty Font
            Name = "ÇlÇr ÇoÉSÉVÉbÉN"
            Size = 9
            Charset = 128
            Weight = 400
            Underline = 0
            Italic = 0
            Strikethrough = 0
         EndProperty
      End
      Begin VB.TextBox txtItem
         Index = 0
         Left = 240
         Top = 1020
         Width = 1800
         Height = 330
         TabIndex = 1
         Text = "á@"
      End
      Begin VB.TextBox txtItem
         Index = 1
         Left = 2220
         Top = 1020
         Width = 1800
         Height = 330
         TabIndex = 2
         Text = "áA"
      End
      Begin MSFlexGridLib.MSFlexGrid grdDetail
         Left = -74760
         Top = 660
         Width = 5700
         Height = 1890
         TabIndex = 3
         Rows = 5
         Cols = 2
         FixedRows = 1
         FixedCols = 0
      End
   End
End
Attribute VB_Name = "frmJpNormal"
Option Explicit

Private Sub Form_Load()
    ' çáê¨ÉfÅ[É^ á@ áA áä Å`
    Dim col As Long
    With grdDetail
        For col = 0 To 1
            .TextMatrix(0, col) = Choose(col + 1, "è§ïiÉRÅ[Éh", "è§ïiñºèÃ")
            .ColWidth(col) = 1800
        Next col
    End With
End Sub

Private Sub cmdSearch_Click()
    Dim rs As ADODB.Recordset
    On Error GoTo SearchError
    Set rs = New ADODB.Recordset
    frmDetail.Show vbModal
    Exit Sub

SearchError:
    MsgBox "åüçıèàóùÇèIóπÇµÇ‹ÇµÇΩÅB"
End Sub
