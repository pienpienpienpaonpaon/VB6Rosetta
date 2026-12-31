VERSION 5.00
Begin VB.Form frmSample
   Caption = "受注照会 & 明細"
   ClientHeight = 4500
   ClientWidth = 8400
   BeginProperty Font
      Name = "ＭＳ Ｐゴシック"
   EndProperty
   Begin VB.Label lblTitle
      Caption = "㈱ 髙橋 <照会> ""東京"" ' C:\VB6"
      Height = 300
      Left = 180
      Top = 120
      Width = 6300
   End
   Begin TabDlg.SSTab sstMain
      Left = 180
      Top = 600
      Width = 7860
      Height = 3600
      Tabs = 2
      Tab = 0
      TabCaption(0) = "検索条件"
      TabCaption(1) = "明細一覧"
      Tab(0).Control(0) = "txtCode(0)"
      Tab(1).Control(0) = "FrameDetails"
      Tab(1).Control(1) = "txtCode(1)"
      Begin VB.TextBox txtCode
         Index = 0
         TabIndex = 0
         Text = "C:\受注"
         Left = -15
         Top = 420
         Width = 1440
         Height = 315
      End
      Begin VB.Frame FrameDetails
         Caption = "検収"
         Left = -74820
         Top = 900
         Width = 7200
         Height = 2160
         Begin VB.CheckBox chkDone
            Caption = "検収済"
            Height = 300
            Left = 300
            Top = 360
            Width = 1440
            Value = 1 ' Checked
         End
         Begin MSFlexGridLib.MSFlexGrid grdDetail
            Rows = 10
            Cols = 4
            FixedRows = 1
            FixedCols = 1
            Left = 300
            Top = 720
            Width = 6300
            Height = 1230
         End
      End
      Begin VB.TextBox txtCode
         Index = 1
         Left = -90
         Top = 420
         Width = 1440
         Height = 315
      End
      Begin LegacyWidgets.Preview imgLegacy
         Picture = "frmSample.frx":0000
         Left = 60
         Top = 900
         Width = 1200
         Height = 1260
      End
   End
End
Attribute VB_Name = "frmSample"
Option Explicit
Private Sub Form_Load()
    ' Property names below are outside the screen definition.
    Debug.Print "Begin VB.Label lblCode"
End Sub
