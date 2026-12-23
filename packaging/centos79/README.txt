考勤统计工具 v0.4.1 — CentOS 7.9 x86_64 命令行版

适用环境
- CentOS Linux 7.9.2009 x86_64（glibc 2.17）。
- 无需安装 Python；包内包含计算引擎及运行依赖。
- 此包提供计算与 Excel 导出，不包含桌面图形界面。

使用方法
解压后进入目录，执行：

./attendance-engine calculate --input /path/to/report.xlsx

同员工多份报表：

./attendance-engine calculate --input 10月.xlsx 11月.xlsx 12月.xlsx \
  --export-root ./export_report --json-output ./result.json \
  --lunch-start 12:00 --lunch-end 13:00

参数说明
--input         必填，一个或多个 .xlsx 报表。
--export-root   可选，导出目录；默认首个源文件旁的 export_report。
--json-output   可选，同时保存完整 JSON 统计结果。
--lunch-start   可选，午休开始，默认 12:00。
--lunch-end     可选，午休结束，默认 13:30。

多员工报表会在结果 JSON 中按员工分别汇总；输出 Excel 包含员工汇总和每日明细。
考勤文件在本机读取；联网仅用于更新法定节假日安排。离线时使用包内工作日历规则。
