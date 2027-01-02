VERSION 5.00
Begin VB.Form frmOrderInquiry
   Caption         =   "受注照会・明細"
   ClientHeight    =   6900
   ClientWidth     =   10800
   MDIChild        =   -1  'True
   BeginProperty Font
      Name            =   "ＭＳ Ｐゴシック"
      Size            =   9
   EndProperty
   Begin VB.Frame fraSearch
      Caption         =   "検索条件"
      Height          =   1320
      Left            =   180
      Top             =   180
      Width           =   10440
      Begin VB.Label lblOrderNo
         Caption         =   "受注番号"
         Height          =   270
         Left            =   240
         Top             =   390
         Width           =   1200
      End
      Begin VB.TextBox txtOrderNo
         Height          =   330
         Left            =   1440
         TabIndex        =   0
         Text            =   "ORD-2026-0105"
         Top             =   330
         Width           =   2160
      End
      Begin VB.Label lblCustomer
         Caption         =   "得意先"
         Height          =   270
         Left            =   3900
         Top             =   390
         Width           =   1050
      End
      Begin VB.ComboBox cboCustomer
         Height          =   330
         Left            =   4950
         TabIndex        =   1
         Text            =   "サンプル商事株式会社"
         Top             =   330
         Width           =   3000
      End
      Begin VB.CheckBox chkConfirmed
         Caption         =   "確定済のみ"
         Height          =   300
         Left            =   1440
         TabIndex        =   2
         Top             =   810
         Value           =   1  'Checked
         Width           =   1800
      End
      Begin VB.CheckBox chkUnshipped
         Caption         =   "未出荷のみ"
         Height          =   300
         Left            =   3480
         TabIndex        =   3
         Top             =   810
         Value           =   0  'Unchecked
         Width           =   1800
      End
      Begin VB.CommandButton cmdSearch
         Caption         =   "検索(&S)"
         Default         =   -1  'True
         Height          =   390
         Left            =   8280
         TabIndex        =   4
         Top             =   300
         Width           =   1920
      End
      Begin VB.CommandButton cmdClear
         Caption         =   "クリア(&C)"
         Height          =   390
         Left            =   8280
         TabIndex        =   5
         Top             =   780
         Width           =   1920
      End
   End
   Begin TabDlg.SSTab sstMain
      Height          =   4320
      Left            =   180
      TabIndex        =   12
      Top             =   1680
      Width           =   10440
      Tabs            =   2
      Tab             =   0
      TabCaption(0)   =   "受注一覧"
      Tab(0).ControlCount=   4
      Tab(0).Control(0)=   "grdOrders"
      Tab(0).Control(1)=   "lblCount"
      Tab(0).Control(2)=   "lblTotalCaption"
      Tab(0).Control(3)=   "txtTotalAmount"
      TabCaption(1)   =   "配送・検収情報"
      Tab(1).ControlCount=   1
      Tab(1).Control(0)=   "fraDelivery"
      Begin MSFlexGridLib.MSFlexGrid grdOrders
         Cols            =   5
         FixedCols       =   1
         FixedRows       =   1
         Height          =   2880
         Left            =   240
         Rows            =   8
         TabIndex        =   6
         Top             =   570
         Width           =   9960
      End
      Begin VB.Label lblCount
         Caption         =   "該当件数: 12 件"
         Height          =   270
         Left            =   240
         Top             =   3690
         Width           =   2400
      End
      Begin VB.Label lblTotalCaption
         Caption         =   "合計金額 (円):"
         Height          =   270
         Left            =   6360
         Top             =   3690
         Width           =   1680
      End
      Begin VB.TextBox txtTotalAmount
         Alignment       =   1  'Right Justify
         Height          =   330
         Left            =   8100
         Locked          =   -1  'True
         TabIndex        =   7
         Text            =   "1,285,000"
         Top             =   3630
         Width           =   2100
      End
      Begin VB.Frame fraDelivery
         Caption         =   "配送・検収"
         Height          =   3390
         Left            =   -74760
         Top             =   570
         Width           =   9960
         Begin VB.Label lblShipDate
            Caption         =   "出荷予定日"
            Height          =   270
            Left            =   300
            Top             =   450
            Width           =   1440
         End
         Begin VB.TextBox txtShipDate
            Height          =   330
            Left            =   1800
            TabIndex        =   13
            Text            =   "2026/05/15"
            Top             =   390
            Width           =   2100
         End
         Begin VB.CheckBox chkInspected
            Caption         =   "検収完了"
            Height          =   300
            Left            =   4320
            TabIndex        =   14
            Top             =   420
            Value           =   1  'Checked
            Width           =   1800
         End
         Begin VB.Label lblMemo
            Caption         =   "備考"
            Height          =   270
            Left            =   300
            Top             =   1020
            Width           =   1440
         End
         Begin VB.TextBox txtMemo
            Height          =   1800
            Left            =   1800
            MultiLine       =   -1  'True
            TabIndex        =   15
            Text            =   "午前中指定・検収書同梱"
            Top             =   960
            Width           =   7500
         End
      End
   End
   Begin VB.CommandButton cmdDetail
      Caption         =   "詳細表示(&D)"
      Height          =   420
      Left            =   180
      TabIndex        =   8
      Top             =   6210
      Width           =   1920
   End
   Begin VB.CommandButton cmdCustomer
      Caption         =   "得意先照会(&M)"
      Height          =   420
      Left            =   2280
      TabIndex        =   9
      Top             =   6210
      Width           =   1920
   End
   Begin VB.CommandButton cmdExport
      Caption         =   "CSV出力(&E)"
      Height          =   420
      Left            =   4380
      TabIndex        =   10
      Top             =   6210
      Width           =   1920
   End
   Begin VB.CommandButton cmdClose
      Cancel          =   -1  'True
      Caption         =   "閉じる(&X)"
      Height          =   420
      Left            =   8700
      TabIndex        =   11
      Top             =   6210
      Width           =   1920
   End
End
Attribute VB_Name = "frmOrderInquiry"
Option Explicit

Private mCurrentOrderNo As String
Private mTotalAmount As Currency

Private Sub Form_Load()
    modMain.LoadCustomerCombo cboCustomer
    SearchOrders
End Sub

Private Sub cmdSearch_Click()
    SearchOrders
End Sub

Private Sub SearchOrders()
    On Error GoTo ErrHandler
    Dim cn As Object
    Dim rs As Object
    Dim sql As String
    Dim rowCount As Long

    Set cn = modMain.OpenDbConnection()
    sql = "SELECT order_no, customer_name, order_date, total_amount, status FROM t_orders WHERE order_no LIKE ?"
    Set rs = CreateObject("ADODB.Recordset")
    rs.Open sql, cn

    grdOrders.Rows = 1
    rowCount = 0
    Do While Not rs.EOF
        rowCount = rowCount + 1
        rs.MoveNext
    Loop

    rs.Close
    cn.Close
    cmdDetail.Enabled = True
    lblCount.Caption = "該当件数: " & CStr(rowCount) & " 件"
    Exit Sub
ErrHandler:
    MsgBox "受注データの検索に失敗しました。", vbCritical
End Sub

Private Sub cmdClear_Click()
    txtOrderNo.Text = ""
    chkConfirmed.Value = 0
    chkUnshipped.Value = 0
End Sub

Private Sub cmdDetail_Click()
    frmOrderDetail.Show vbModal
End Sub

Private Sub cmdCustomer_Click()
    frmCustomerMaster.Show
End Sub

Private Sub cmdExport_Click()
    Dim filePath As String
    filePath = App.Path & "\orders.csv"
    Open filePath For Output As #1
    Print #1, "order_no,customer_name,total_amount"
    Close #1
    MsgBox "CSV を出力しました。", vbInformation
End Sub

Private Sub cmdClose_Click()
    Unload Me
End Sub
