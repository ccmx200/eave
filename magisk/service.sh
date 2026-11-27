#!/system/bin/sh
# 开机后：停掉 DuerOS 看门狗/守护服务，固化默认桌面，拉起映间面板
i=0
while [ "$(getprop sys.boot_completed)" != "1" ] && [ $i -lt 60 ]; do
  sleep 2
  i=$((i+1))
done
sleep 6
stop dershow_localservice >/dev/null 2>&1
stop asguard >/dev/null 2>&1
cmd package set-home-activity com.margin.home/.MainActivity >/dev/null 2>&1
settings put secure enabled_notification_listeners com.margin.home/com.margin.home.MediaListener >/dev/null 2>&1
settings put secure enabled_accessibility_services com.margin.home/com.margin.home.NavService >/dev/null 2>&1
settings put secure accessibility_enabled 1 >/dev/null 2>&1
# 允许映间读取系统「使用情况」，首页足迹卡才有真实数据
appops set com.margin.home GET_USAGE_STATS allow >/dev/null 2>&1
# 允许映间弹悬浮窗（任意页面上的小布面板）
appops set com.margin.home SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1
am start -n com.margin.home/.MainActivity >/dev/null 2>&1
# 后台清理：每 30 分钟回收一次缓存进程（1G 内存的机器，缓存进程会挤占可用内存）
( while true; do sleep 1800; am kill-all >/dev/null 2>&1; pm trim-caches 64M >/dev/null 2>&1; done ) &
# 预热音乐 APP：让 skill Provider 的 Flutter 通道在开机后就绪（margin_warm 会让它自
# 己退回后台，不盖住映间桌面），避免第一次点歌返回 skill not ready。
am start -n com.md3music.md3music/com.md3music.md3music.LauncherModernIcon --ez margin_warm true >/dev/null 2>&1
sleep 10
# 预热完再把映间拉回前台（HOME 语义，不重建）
am start -n com.margin.home/.MainActivity >/dev/null 2>&1
