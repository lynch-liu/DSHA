@echo off
rem t16 AUDIT-refs rerun wrapper (Windows PowerShell 5.1 host; ASCII only)
cd /d C:\LOCAL\DSHA\repo
C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe -NoProfile -ExecutionPolicy Bypass -File "C:\LOCAL\DSHA\repo\spike\evidence\AUDIT-refs\audit.ps1"
