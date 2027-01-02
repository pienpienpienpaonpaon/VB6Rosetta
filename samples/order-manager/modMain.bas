Attribute VB_Name = "modMain"
Option Explicit

Public gConnectionString As String
Public gLoginUser As String

Public Sub Main()
    gConnectionString = "Provider=SQLOLEDB;Data Source=localhost;Initial Catalog=OrderDB;"
    frmLogin.Show
End Sub

Public Function OpenDbConnection() As Object
    Dim cn As Object
    Set cn = CreateObject("ADODB.Connection")
    cn.Open gConnectionString
    Set OpenDbConnection = cn
End Function

Public Sub LoadCustomerCombo(ByVal cbo As ComboBox)
    cbo.Clear
    cbo.AddItem "サンプル商事株式会社"
    cbo.AddItem "東洋ロジスティクス株式会社"
End Sub
