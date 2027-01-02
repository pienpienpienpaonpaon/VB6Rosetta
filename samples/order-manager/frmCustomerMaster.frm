VERSION 5.00
Begin VB.Form frmCustomerMaster
   Caption         =   "得意先マスタ"
   ClientHeight    =   3480
   ClientWidth     =   6360
   MDIChild        =   -1  'True
   BeginProperty Font
      Name            =   "ＭＳ Ｐゴシック"
      Size            =   9
   EndProperty
   Begin VB.Label lblCode
      Caption         =   "得意先コード"
      Height          =   270
      Left            =   360
      Top             =   420
      Width           =   1440
   End
   Begin VB.TextBox txtCode
      Height          =   330
      Left            =   1920
      TabIndex        =   0
      Text            =   "C0001"
      Top             =   360
      Width           =   1920
   End
   Begin VB.Label lblName
      Caption         =   "得意先名"
      Height          =   270
      Left            =   360
      Top             =   1020
      Width           =   1440
   End
   Begin VB.TextBox txtName
      Height          =   330
      Left            =   1920
      TabIndex        =   1
      Text            =   "サンプル商事株式会社"
      Top             =   960
      Width           =   3960
   End
   Begin VB.CommandButton cmdSave
      Caption         =   "保存(&S)"
      Default         =   -1  'True
      Height          =   420
      Left            =   2400
      TabIndex        =   2
      Top             =   2400
      Width           =   1680
   End
   Begin VB.CommandButton cmdClose
      Cancel          =   -1  'True
      Caption         =   "閉じる(&X)"
      Height          =   420
      Left            =   4320
      TabIndex        =   3
      Top             =   2400
      Width           =   1560
   End
End
Attribute VB_Name = "frmCustomerMaster"
Option Explicit

Private Declare Function GetPrivateProfileString Lib "kernel32" Alias "GetPrivateProfileStringA" (ByVal lpApplicationName As String, ByVal lpKeyName As String, ByVal lpDefault As String, ByVal lpReturnedString As String, ByVal nSize As Long, ByVal lpFileName As String) As Long

Private Sub cmdSave_Click()
    Dim buf As String
    buf = Space$(256)
    Call GetPrivateProfileString("Customer", "DefaultName", "", buf, 256, App.Path & "\app.ini")
    MsgBox "得意先マスタを保存しました。", vbInformation
End Sub

Private Sub cmdClose_Click()
    Unload Me
End Sub
