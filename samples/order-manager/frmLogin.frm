VERSION 5.00
Begin VB.Form frmLogin
   Caption         =   "ログイン"
   ClientHeight    =   2880
   ClientWidth     =   5160
   BeginProperty Font
      Name            =   "ＭＳ Ｐゴシック"
      Size            =   9
   EndProperty
   Begin VB.Label lblUserId
      Caption         =   "ユーザーID"
      Height          =   270
      Left            =   360
      TabIndex        =   0
      Top             =   420
      Width           =   1320
   End
   Begin VB.TextBox txtUserId
      Height          =   330
      Left            =   1800
      TabIndex        =   1
      Text            =   "yamada"
      Top             =   360
      Width           =   2880
   End
   Begin VB.Label lblPassword
      Caption         =   "パスワード"
      Height          =   270
      Left            =   360
      TabIndex        =   2
      Top             =   1020
      Width           =   1320
   End
   Begin VB.TextBox txtPassword
      Height          =   330
      Left            =   1800
      PasswordChar    =   "*"
      TabIndex        =   3
      Text            =   "password"
      Top             =   960
      Width           =   2880
   End
   Begin VB.CommandButton cmdLogin
      Caption         =   "ログイン(&L)"
      Default         =   -1  'True
      Height          =   420
      Left            =   1320
      TabIndex        =   4
      Top             =   1920
      Width           =   1560
   End
   Begin VB.CommandButton cmdCancel
      Cancel          =   -1  'True
      Caption         =   "終了(&X)"
      Height          =   420
      Left            =   3120
      TabIndex        =   5
      Top             =   1920
      Width           =   1560
   End
End
Attribute VB_Name = "frmLogin"
Option Explicit

Private Sub cmdLogin_Click()
    gLoginUser = txtUserId.Text
    frmMain.Show
    Unload Me
End Sub

Private Sub cmdCancel_Click()
    Unload Me
End Sub
