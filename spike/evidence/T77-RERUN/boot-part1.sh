#!/system/bin/sh
am force-stop com.dsh.shell
am start -n com.dsh.shell/.MainActivity
echo STARTED