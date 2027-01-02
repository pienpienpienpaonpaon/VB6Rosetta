VERSION 5.00
Begin VB.MDIForm frmMain
   Caption         =   "ó’ŠÇ—ƒVƒXƒeƒ€"
   ClientHeight    =   7560
   ClientWidth     =   11880
   BeginProperty Font
      Name            =   "‚l‚r ‚oƒSƒVƒbƒN"
      Size            =   9
   EndProperty
End
Attribute VB_Name = "frmMain"
Option Explicit

Private Sub MDIForm_Load()
    frmOrderInquiry.Show
End Sub

Private Sub mnuOrderInquiry_Click()
    frmOrderInquiry.Show
End Sub

Private Sub mnuCustomerMaster_Click()
    frmCustomerMaster.Show
End Sub

Private Sub mnuExit_Click()
    Unload Me
End Sub
