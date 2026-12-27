
Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
public class RM {
  [DllImport("rstrtmgr.dll", CharSet=CharSet.Unicode)] public static extern int RmStartSession(out uint p, uint f, string k);
  [DllImport("rstrtmgr.dll")] public static extern int RmRegisterResources(uint s, uint n, string[] f, uint na, IntPtr a, uint nw, IntPtr w);
  [DllImport("rstrtmgr.dll")] public static extern int RmGetList(uint s, out uint cnt, out uint needed, [In,Out] RM_PROCESS_INFO[] buf, ref uint ri);
  [StructLayout(LayoutKind.Sequential)] public struct RM_PROCESS_INFO { public uint dwProcessId; public System.Runtime.InteropServices.ComTypes.FILETIME ProcessStartTime; [MarshalAs(UnmanagedType.ByValTStr, SizeConst=256)] public string strAppName; [MarshalAs(UnmanagedType.ByValTStr, SizeConst=64)] public string strServiceShortName; public uint ApplicationType; public uint AppStatus; public uint TSSessionId; [MarshalAs(UnmanagedType.Bool)] public bool bRestartable; }
}
"@
$key = [guid]::NewGuid().ToString()
$p = 0
[RM]::RmStartSession([ref]$p, 0, $key) | Out-Null
$file = 'C:\LOCAL\DSHA\repo\android\build\assets\engine\engine.zip'
[RM]::RmRegisterResources($p, 1, @($file), 0, [IntPtr]::Zero, 0, [IntPtr]::Zero) | Out-Null
$cnt = 0; $needed = 0
$rc = [RM]::RmGetList($p, [ref]$cnt, [ref]$needed, $null, [ref]$needed)
if ($rc -eq 234) {
  $buf = New-Object RM+RM_PROCESS_INFO[] $needed
  $ri = $needed
  [RM]::RmGetList($p, [ref]$cnt, [ref]$needed, $buf, [ref]$ri) | Out-Null
  foreach ($i in 0..([Math]::Min($cnt, $buf.Length)-1)) {
    $proc = Get-Process -Id $buf[$i].dwProcessId -ErrorAction SilentlyContinue
    Write-Output ("LOCKER: pid=" + $buf[$i].dwProcessId + " name=" + $proc.ProcessName + " start=" + $proc.StartTime)
  }
} else { Write-Output "RmGetList rc=$rc (0=no locks, 5=more)" }
