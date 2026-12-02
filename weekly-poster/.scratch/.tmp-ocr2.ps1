param([string]$Path, [string]$Out)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$asTask = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
  $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]
function Await($op, $t) {
  $task = $asTask.MakeGenericMethod($t).Invoke($null, @($op))
  $task.Wait(-1) | Out-Null
  $task.Result
}
$null = [Windows.Storage.StorageFile, Windows.Storage, ContentType=WindowsRuntime]
$null = [Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType=WindowsRuntime]
$null = [Windows.Graphics.Imaging.BitmapDecoder, Windows.Foundation, ContentType=WindowsRuntime]
$file = Await ([Windows.Storage.StorageFile]::GetFileFromPathAsync($Path)) ([Windows.Storage.StorageFile])
$stream = Await ($file.OpenAsync([Windows.Storage.FileAccessMode]::Read)) ([Windows.Storage.Streams.IRandomAccessStream])
$decoder = Await ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($stream)) ([Windows.Graphics.Imaging.BitmapDecoder])
$bitmap = Await ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
$engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromUserProfileLanguages()
$result = Await ($engine.RecognizeAsync($bitmap)) ([Windows.Media.Ocr.OcrResult])
$out = New-Object System.Collections.ArrayList
foreach ($line in $result.Lines) {
  $xs = @(); $ys = @(); $xe = @(); $ye = @()
  foreach ($wd in $line.Words) {
    $r = $wd.BoundingRect
    $xs += $r.X; $ys += $r.Y; $xe += ($r.X + $r.Width); $ye += ($r.Y + $r.Height)
  }
  $rec = [ordered]@{
    text = $line.Text
    x = [int](($xs | Measure-Object -Minimum).Minimum)
    y = [int](($ys | Measure-Object -Minimum).Minimum)
    w = [int]((($xe | Measure-Object -Maximum).Maximum) - (($xs | Measure-Object -Minimum).Minimum))
    h = [int]((($ye | Measure-Object -Maximum).Maximum) - (($ys | Measure-Object -Minimum).Minimum))
    words = $line.Words.Count
  }
  $null = $out.Add([pscustomobject]$rec)
}
$out | ConvertTo-Json -Depth 4 | Set-Content -Path $Out -Encoding UTF8
Write-Output ("lines: " + $out.Count)
