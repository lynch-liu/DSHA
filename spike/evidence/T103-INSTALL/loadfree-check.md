# t30 时序实测前负载自检（队长纪律：混进判定表的数按假数处理）

每次矩阵跑次前执行，输出一并入档；每个计时数字标注 load-free / contended。

```powershell
# 1) 主机侧重建进程必须为 0（x64 重建 job 让位后）
Get-Process bash,ninja -ErrorAction SilentlyContinue | Measure-Object | % Count
# 2) .build-x86_64 近 5 分钟零写入
Get-ChildItem C:\LOCAL\DSHA\.build-x86_64 -Recurse -File -EA SilentlyContinue |
  Sort-Object LastWriteTime -Descending | Select-Object -First 1 |
  % { "{0}  {1}" -f $_.LastWriteTime.ToString('HH:mm:ss'), $_.Name }
# 3) 模拟器 adb 在线
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices
```

判定：① 计数为 0 ② 最新文件 mtime 早于跑次开始 5 分钟 ③ 目标模拟器 online ⇒ load-free；
任一不满足 ⇒ contended，该跑次的计时数字只记录不采信。
