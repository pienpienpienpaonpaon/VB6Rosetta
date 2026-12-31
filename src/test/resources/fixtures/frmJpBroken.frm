VERSION 5.00
Object = "{F0C0A400-0000-4000-8000-000000000001}#1.0#0"; "TESTONLY.OCX"
Begin VB.Form frmJpBroken
   Caption = "構文エラーの確認 ㈱"
   ClientHeight = 2400
   ClientWidth = 3600
   Begin TestOnlyWidgets.TestOnlyControl ocxUnknown
      Caption = "未対応の合成コントロール"
      Left = 240
      Top = 360
      Width = 2160
      Height = 600
   End
   Begin VB.CommandButton cmdRetry
      Caption = "再検索"
      Left = 240
      Top = 1200
      Width = 1020
      Height = 330
   End
End
Attribute VB_Name = "frmJpBroken"
Option Explicit

Private Sub Form_Load()
    Dim quantity As Long
    quantity = )
End Sub

Private Sub cmdRetry_Click()
    frmDetail.Show vbModal
End Sub
