VERSION 5.00
Begin VB.Form frmOrderDetail
   Caption         =   "éÛíçè⁄ç◊ÅEìoò^"
   ClientHeight    =   3720
   ClientWidth     =   6600
   BeginProperty Font
      Name            =   "ÇlÇr ÇoÉSÉVÉbÉN"
      Size            =   9
   EndProperty
   Begin VB.Label lblOrderNo
      Caption         =   "éÛíçî‘çÜ"
      Height          =   270
      Left            =   360
      Top             =   420
      Width           =   1320
   End
   Begin VB.TextBox txtOrderNo
      Height          =   330
      Left            =   1800
      TabIndex        =   0
      Text            =   "ORD-2026-0105"
      Top             =   360
      Width           =   2400
   End
   Begin VB.Label lblCustomer
      Caption         =   "ìæà”êÊ"
      Height          =   270
      Left            =   360
      Top             =   1020
      Width           =   1320
   End
   Begin VB.TextBox txtCustomer
      Height          =   330
      Left            =   1800
      TabIndex        =   1
      Text            =   "ÉTÉìÉvÉãè§éñäîéÆâÔé–"
      Top             =   960
      Width           =   3120
   End
   Begin VB.CommandButton cmdRefCustomer
      Caption         =   "éQè∆..."
      Height          =   330
      Left            =   5040
      TabIndex        =   2
      Top             =   960
      Width           =   1080
   End
   Begin VB.Label lblAmount
      Caption         =   "éÛíçã‡äz"
      Height          =   270
      Left            =   360
      Top             =   1620
      Width           =   1320
   End
   Begin VB.TextBox txtAmount
      Alignment       =   1  'Right Justify
      Height          =   330
      Left            =   1800
      TabIndex        =   3
      Text            =   "1,285,000"
      Top             =   1560
      Width           =   2400
   End
   Begin VB.CommandButton cmdSave
      Caption         =   "ï€ë∂(&S)"
      Default         =   -1  'True
      Height          =   420
      Left            =   2640
      TabIndex        =   4
      Top             =   2760
      Width           =   1680
   End
   Begin VB.CommandButton cmdClose
      Cancel          =   -1  'True
      Caption         =   "ï¬Ç∂ÇÈ(&X)"
      Height          =   420
      Left            =   4560
      TabIndex        =   5
      Top             =   2760
      Width           =   1560
   End
End
Attribute VB_Name = "frmOrderDetail"
Option Explicit

Private Sub cmdSave_Click()
    Dim cn As Object
    Dim sql As String
    Set cn = modMain.OpenDbConnection()
    sql = "UPDATE t_orders SET total_amount = ? WHERE order_no = ?"
    cn.Execute sql
    cn.Close
    MsgBox "éÛíçÉfÅ[É^Çï€ë∂ÇµÇ‹ÇµÇΩÅB", vbInformation
End Sub

Private Sub cmdRefCustomer_Click()
    frmCustomerMaster.Show
End Sub

Private Sub cmdClose_Click()
    Unload Me
End Sub
