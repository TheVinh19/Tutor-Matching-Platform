# Writes the sample exams of the import tests with Word itself, so the tests read what Word really saves. Run again only to change them:
#   powershell -ExecutionPolicy Bypass -File make.ps1
# Every text here was written for Lumi. Needs Word on Windows.
param([string]$Out = $PSScriptRoot, [string]$Template = "")
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing

$picture = Join-Path $env:TEMP "lumi-triangle.png"
$bmp = New-Object System.Drawing.Bitmap 240, 160
$g = [System.Drawing.Graphics]::FromImage($bmp); $g.Clear([System.Drawing.Color]::White)
$pen = New-Object System.Drawing.Pen ([System.Drawing.Color]::Black), 3
$g.DrawPolygon($pen, [System.Drawing.Point[]]@((New-Object System.Drawing.Point 20, 140), (New-Object System.Drawing.Point 220, 140), (New-Object System.Drawing.Point 20, 20)))
$bmp.Save($picture, [System.Drawing.Imaging.ImageFormat]::Png); $g.Dispose(); $bmp.Dispose()

function New-Exam { $script:doc = $word.Documents.Add(); $script:doc.Content.Font.Name = "Times New Roman"; $script:doc.Content.Font.Size = 12; $script:list = $null; $script:maths = 0 }
function B($t) { @{ t = $t; b = $true } }
function U($t) { @{ t = $t; u = $true } }
function Red($t) { @{ t = $t; c = 255 } }
# A formula by its name below. Word turns only some typed formulas into real ones, so they are put into the file and Word saves it again.
function M($t) { @{ t = "@@$t@@"; m = $true } }
function T($t) { "<m:r><m:t>$t</m:t></m:r>" }
function Sup($e, $s) { "<m:sSup><m:e>$e</m:e><m:sup>$s</m:sup></m:sSup>" }
function Frac($n, $d) { "<m:f><m:num>$n</m:num><m:den>$d</m:den></m:f>" }
$formulas = @{
  half = Frac (T 1) (T 2)
  frac = Frac ((Sup (T x) (T 2)) + (T "-1")) (T "x+1")
  root = "<m:rad><m:radPr><m:degHide m:val='1'/></m:radPr><m:deg/><m:e>$(T 'x+1')</m:e></m:rad>"
  cube = "<m:rad><m:deg>$(T 3)</m:deg><m:e>$(T x)</m:e></m:rad>"
  subsup = "<m:sSubSup><m:e>$(T x)</m:e><m:sub>$(T 1)</m:sub><m:sup>$(T 2)</m:sup></m:sSubSup>$(T '+')<m:sSub><m:e>$(T x)</m:e><m:sub>$(T 2)</m:sub></m:sSub>"
  integral = "<m:nary><m:sub>$(T 0)</m:sub><m:sup>$(T 1)</m:sup><m:e>$(Sup (T x) (T 2))$(T 'dx')</m:e></m:nary>"
  system = "<m:d><m:dPr><m:begChr m:val='{'/><m:endChr m:val=''/></m:dPr><m:e><m:eqArr><m:e>$(T 'x+y=3')</m:e><m:e>$(T 'x-y=1')</m:e></m:eqArr></m:e></m:d>"
  matrix = "<m:d><m:e><m:m><m:mr><m:e>$(T 1)</m:e><m:e>$(T 2)</m:e></m:mr><m:mr><m:e>$(T 3)</m:e><m:e>$(T 4)</m:e></m:mr></m:m></m:e></m:d>"
  sum = "<m:nary><m:naryPr><m:chr m:val='&#8721;'/></m:naryPr><m:sub>$(T 'i=1')</m:sub><m:sup>$(T n)</m:sup><m:e>$(T i)</m:e></m:nary>"
  limit = "<m:func><m:fName><m:limLow><m:e>$(T lim)</m:e><m:lim>$(T 'x&#8594;0')</m:lim></m:limLow></m:fName><m:e>$(Frac ('<m:func><m:fName>' + (T sin) + '</m:fName><m:e>' + (T x) + '</m:e></m:func>') (T x))</m:e></m:func>"
  vector = "<m:acc><m:accPr><m:chr m:val='&#8407;'/></m:accPr><m:e>$(T AB)</m:e></m:acc>"
  nine = "$(Sup (T x) (T 2))$(T '=9')"
  three = "$(Sup (T 3) (T 2))$(T '=9')"
  line = T "2x+1=5"
}
# One paragraph of parts. level: 1 for a question, 2 for an option, both numbered by Word.
function P([object[]]$parts, [int]$level = 0) {
  $r = $doc.Range($doc.Content.End - 1, $doc.Content.End - 1); $start = $r.Start
  $texts = $parts | ForEach-Object { if ($_ -is [hashtable]) { $_.t } else { [string]$_ } }
  $r.InsertAfter(($texts -join "") + "`r")
  $p = $doc.Range($start, $doc.Content.End - 1)
  $p.Font.Bold = 0; $p.Font.Underline = 0; $p.Font.Color = -16777216
  if ($level -gt 0) {
    if (-not $script:list) {
      $script:list = $doc.ListTemplates.Add($true)
      $one = $list.ListLevels.Item(1); $one.NumberFormat = "Câu %1."; $one.NumberStyle = 0; $one.TrailingCharacter = 1
      $two = $list.ListLevels.Item(2); $two.NumberFormat = "%2."; $two.NumberStyle = 3; $two.TrailingCharacter = 0; $two.ResetOnHigher = 1
      $script:first = $true
    }
    $p.ListFormat.ApplyListTemplate($list, (-not $first), 0); $script:first = $false
    $doc.Range($start, $start).Paragraphs.Item(1).Range.ListFormat.ListLevelNumber = $level
  } else { $p.ListFormat.RemoveNumbers() }
  $at = $start; $spans = @()
  for ($i = 0; $i -lt $parts.Count; $i++) { $len = @($texts)[$i].Length; $spans += , @($at, ($at + $len), $parts[$i]); $at += $len }
  [array]::Reverse($spans)
  foreach ($s in $spans) {
    if ($s[2] -isnot [hashtable]) { continue }
    $x = $doc.Range($s[0], $s[1])
    if ($s[2].b) { $x.Font.Bold = 1 }
    if ($s[2].u) { $x.Font.Underline = 1 }
    if ($s[2].c) { $x.Font.Color = $s[2].c }
    if ($s[2].m) { $x.Font.Size = 20; $script:maths++ } # a run of its own
  }
}
function Add-Table([string[][]]$rows) {
  $r = $doc.Range($doc.Content.End - 1, $doc.Content.End - 1); $r.ListFormat.RemoveNumbers()
  $t = $doc.Tables.Add($r, $rows.Count, $rows[0].Count); $t.Borders.Enable = 1
  for ($i = 0; $i -lt $rows.Count; $i++) { for ($j = 0; $j -lt $rows[$i].Count; $j++) { $t.Cell($i + 1, $j + 1).Range.Text = $rows[$i][$j] } }
  $doc.Content.InsertParagraphAfter()
}
function Add-Picture { $r = $doc.Range($doc.Content.End - 1, $doc.Content.End - 1); $null = $doc.InlineShapes.AddPicture($picture, $false, $true, $r); $doc.Content.InsertParagraphAfter() }
function Write-Formulas([string]$path) {
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  $zip = [System.IO.Compression.ZipFile]::Open($path, "Update")
  try {
    $entry = $zip.GetEntry("word/document.xml"); $in = New-Object System.IO.StreamReader $entry.Open(); $xml = $in.ReadToEnd(); $in.Close()
    $xml = [regex]::Replace($xml, '(?s)<w:r(?: [^>]*)?>(?:(?!</w:r>).)*?<w:t[^>]*>@@(\w+)@@</w:t></w:r>', { param($m) "<m:oMath>$($formulas[$m.Groups[1].Value])</m:oMath>" })
    $entry.Delete(); $out = New-Object System.IO.StreamWriter $zip.CreateEntry("word/document.xml").Open(); $out.Write($xml); $out.Close()
  } finally { $zip.Dispose() }
}
function Save-Exam([string]$path, [string]$pdf = "") {
  $doc.RemovePersonalInformation = $true
  $doc.SaveAs2($path, 16)
  if ($maths -gt 0) {
    $doc.Close(0); Write-Formulas $path; $script:doc = $word.Documents.Open($path)
    if ($doc.OMaths.Count -ne $maths) { throw "Word read $($doc.OMaths.Count) of $maths formulas" }
    $doc.Range(0, 1).Font.Size = $doc.Range(0, 1).Font.Size; $doc.Saved = $false; $doc.SaveAs2("$path.tmp.docx", 16); $doc.Close(0); Move-Item -Force "$path.tmp.docx" $path; $script:doc = $word.Documents.Open($path)
  }
  if ($pdf) { $doc.ExportAsFixedFormat($pdf, 17) }
  $doc.Close(0); Write-Output (Split-Path $path -Leaf)
}

$word = New-Object -ComObject Word.Application
try {
  $word.Visible = $false; $word.DisplayAlerts = 0
  # 1. Numbers made by Word, ten formulas.
  New-Exam
  P @(B "ĐỀ KIỂM TRA CÔNG THỨC")
  $math = @(@("Rút gọn ", "frac"), @("Tính ", "root"), @("Tính ", "cube"), @("Tính ", "subsup"), @("Tính ", "integral"), @("Giải hệ ", "system"),
    @("Tính định thức của ", "matrix"), @("Tính tổng ", "sum"), @("Tìm ", "limit"), @("Cho vectơ ", "vector"))
  foreach ($q in $math) { P @($q[0], (M $q[1]), " rồi chọn đáp án đúng.") 1; P @("một") 2; P @("hai") 2; P @((M "half")) 2; P @("không có") 2 }
  Save-Exam "$Out\cong-thuc.docx"

  # 2. A table, a picture, four options in one line.
  New-Exam
  P @(B "Câu 1. ", "Bảng sau ghi số sách đã đọc. Ai đọc nhiều nhất?")
  Add-Table @(@("Bạn", "Số sách"), @("An", "3"), @("Bình", "5"), @("Chi", "4"), @("Dũng", "1"))
  P @("A. An`tB. Bình`tC. Chi`tD. Dũng")
  P @("Đáp án: B")
  P @(B "Câu 2. ", "Tam giác trong hình là tam giác gì?")
  Add-Picture
  P @("A. Đều`tB. Vuông`tC. Cân`tD. Tù")
  P @("Đáp án: B")
  P @("Lời giải: Hình có một góc vuông. Xem lại Câu 1 của phần trước nếu cần.")
  Save-Exam "$Out\bang-va-anh.docx" "$Out\bang-va-anh.pdf"

  # 3. Right options in bold and a table of keys at the end that says the same.
  New-Exam
  P @("Câu 1. Số nào chẵn?"); P @("A. 1"); P @((B "B. 2")); P @("C. 3"); P @("D. 5")
  P @("Câu 2. Số nào lẻ?"); P @((B "A. 7")); P @("B. 2"); P @("C. 4"); P @("D. 6")
  P @("Câu 3. Số nào chia hết cho 5?"); P @("A. 1"); P @("B. 2"); P @("C. 3"); P @((B "D. 10"))
  P @((B "BẢNG ĐÁP ÁN"))
  Add-Table @(@("1", "2", "3"), @("B", "A", "D"))
  Save-Exam "$Out\dam-va-bang.docx"

  # 4. 40 questions, keys in a list at the end.
  New-Exam
  P @(B "ĐỀ THI CUỐI KỲ - MÔN TOÁN"); P @("Thời gian làm bài: 60 phút")
  for ($i = 1; $i -le 40; $i++) { P @("Câu $($i): Kết quả của $i + $i là bao nhiêu?"); P @("A. $($i * 2 - 1)`tB. $($i * 2)`tC. $($i * 2 + 1)`tD. $($i * 2 + 2)") }
  P @(B "ĐÁP ÁN")
  for ($i = 1; $i -le 40; $i += 10) { P @((($i..($i + 9)) | ForEach-Object { "$_.B" }) -join "  ") }
  Save-Exam "$Out\bon-muoi-cau.docx" "$Out\bon-muoi-cau.pdf"

  # 5. Three parts, each counting from 1 again, a passage for two questions and keys by part.
  New-Exam
  P @(B "PHẦN I. Trắc nghiệm nhiều lựa chọn (3,0 điểm)"); P @("Mỗi câu chỉ chọn một phương án.")
  P @("Dựa vào đoạn sau, trả lời câu 1 đến câu 2."); P @("Một cửa hàng bán 12 quyển vở buổi sáng và 18 quyển vở buổi chiều.")
  P @("Câu 1. Cả ngày bán bao nhiêu quyển?"); P @("A. 30`tB. 20`tC. 6`tD. 12")
  P @("Câu 2. Buổi chiều bán nhiều hơn bao nhiêu quyển?"); P @("A. 30`tB. 20`tC. 6`tD. 12")
  P @(B "PHẦN II. Trắc nghiệm đúng sai (4,0 điểm)")
  P @("Câu 1. Cho số 6."); P @("a) 6 là số chẵn."); P @("b) 6 là số nguyên tố."); P @("c) 6 chia hết cho 3."); P @("d) 6 lớn hơn 10.")
  P @(B "PHẦN III. Trả lời ngắn (3,0 điểm)")
  P @("Câu 1. Tính 7 : 2."); P @("Câu 2. Tính 3 x 4.")
  P @(B "ĐÁP ÁN"); P @("PHẦN I"); P @("1.A  2.C"); P @("PHẦN II"); P @("1. a)Đ b)S c)Đ d)S"); P @("PHẦN III"); P @("1. 3,5"); P @("2. 12")
  Save-Exam "$Out\ba-phan.docx" "$Out\ba-phan.pdf"

  # 6. A key that is off by one: it starts at 2 and ends at 6, the exam has questions 1 to 5.
  New-Exam
  for ($i = 1; $i -le 5; $i++) { P @("Câu $i. Số liền sau của $i là số nào?"); P @("A. $($i - 1)`tB. $($i + 1)`tC. $($i + 2)`tD. $($i + 3)") }
  P @(B "BẢNG ĐÁP ÁN"); P @("2.B 3.B 4.B 5.B 6.B")
  Save-Exam "$Out\lech-so.docx"

  # 7. No keys; every option A is bold, as some people set their exams.
  New-Exam
  for ($i = 1; $i -le 4; $i++) { P @("Câu $i. Số nào lớn hơn $($i)?"); P @((B "A. $($i + 1)")); P @("B. $i"); P @("C. 0"); P @("D. $($i - 1)") }
  Save-Exam "$Out\thieu-dap-an.docx"

  if ($Template) {
    New-Exam
    P @(B "TÊN ĐỀ THI")
    P @("Cách dùng: giữ nguyên các dòng bắt đầu bằng PHẦN, Câu, A. B. C. D., a) b) c) d), Đáp án, Lời giải và thay phần chữ còn lại. Xóa dòng này trước khi tải lên.")
    P @(B "PHẦN I. Trắc nghiệm một đáp án (3,0 điểm)"); P @("Mỗi câu chỉ chọn một phương án.")
    P @("Câu 1. Nghiệm dương của ", (M "nine"), " là số nào?"); P @("A. 1`tB. 3`tC. 9`tD. 81"); P @("Đáp án: B"); P @("Lời giải: ", (M "three"), ".")
    P @("Câu 2. (Chọn nhiều đáp án) Số nào chia hết cho 2?"); P @("A. 4`tB. 5`tC. 6`tD. 7"); P @("Đáp án: A, C")
    P @(B "PHẦN II. Trắc nghiệm đúng sai (4,0 điểm)")
    P @("Câu 1. Cho hình vuông có cạnh 2 cm."); P @("a) Chu vi là 8 cm."); P @("b) Diện tích là 8 cm vuông."); P @("c) Bốn góc đều vuông."); P @("d) Hai đường chéo không bằng nhau."); P @("Đáp án: a) Đ b) S c) Đ d) S")
    P @(B "PHẦN III. Trả lời ngắn (2,0 điểm)")
    P @("Câu 1. Tính 7 : 2."); P @("Đáp án: 3,5")
    P @(B "PHẦN IV. Tự luận (1,0 điểm)")
    P @("Câu 1. Trình bày cách giải phương trình ", (M "line"), ".")
    Save-Exam $Template
  }
} finally { $word.Quit(); [void][Runtime.InteropServices.Marshal]::ReleaseComObject($word); Remove-Item $picture -ErrorAction SilentlyContinue }
