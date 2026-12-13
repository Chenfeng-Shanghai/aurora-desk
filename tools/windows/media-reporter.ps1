param(
  [string]$Bridge = "http://192.168.0.8:8791",
  [int]$IntervalMs = 800
)

# 读取 Windows 系统媒体会话（SMTC），把 播放/暂停/进度 发给极光副屏。
Add-Type -AssemblyName System.Runtime.WindowsRuntime

$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
  $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and
  $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]

function Await($op, [Type]$type) {
  $asTask = $asTaskGeneric.MakeGenericMethod($type)
  $task = $asTask.Invoke($null, @($op))
  if (-not $task.Wait(5000)) { return $null }
  return $task.Result
}

[Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime] | Out-Null

$lastSent = [DateTime]::MinValue
$lastPaused = $null
$lastPos = -1

while ($true) {
  try {
    $mgr = Await ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])
    if ($mgr) {
      $session = $null
      $sessions = $mgr.GetSessions()
      foreach ($s in $sessions) {
        $info0 = $s.GetPlaybackInfo()
        if ($info0 -and $info0.PlaybackStatus -eq [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionPlaybackStatus]::Playing) {
          $session = $s
          break
        }
      }
      if (-not $session -and $sessions.Count -gt 0) { $session = $sessions[0] }
      if ($session) {
        $info = $session.GetPlaybackInfo()
        $timeline = $session.GetTimelineProperties()
        $props = Await ($session.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
        $title = if ($props) { $props.Title } else { "" }
        $artist = if ($props) { $props.Artist } else { "" }
        $playing = $info.PlaybackStatus -eq [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionPlaybackStatus]::Playing
        $paused = -not $playing
        $posMs = [int]$timeline.Position.TotalMilliseconds
        $durMs = [int]$timeline.EndTime.TotalMilliseconds
        $now = Get-Date
        $due = ($now - $lastSent).TotalMilliseconds -gt $IntervalMs
        if ($title -and ($due -or $lastPaused -ne $paused -or [math]::Abs($posMs - $lastPos) -gt 2500)) {
          $body = @{
            title = $title
            artist = $artist
            paused = $paused
            positionMs = $posMs
            durationMs = $durMs
          } | ConvertTo-Json -Compress
          Invoke-RestMethod -Uri "$Bridge/api/play" -Method Post -ContentType "application/json" -Body $body -TimeoutSec 3 | Out-Null
          $lastSent = $now
          $lastPaused = $paused
          $lastPos = $posMs
        }
      }
    }
  } catch { }
  Start-Sleep -Milliseconds $IntervalMs
}
