@echo off

rem 设置JVM内存参数
set JAVA_OPTS=-Xms2G -Xmx4G -XX:MaxMetaspaceSize=512M -XX:+UseG1GC -XX:MaxGCPauseMillis=200

echo 正在启动WebGamelistOper...
echo JVM参数: %JAVA_OPTS%

echo 检查jar文件是否存在...
if not exist "target\webGamelistOper-2.0.2.jar" (
    echo 错误: 找不到jar文件，请先编译项目
    echo 执行: mvn clean package
    pause
    exit /b 1
)

rem 检测端口占用：8080 被占（如 Steam 调试端口）时依次尝试 8081-8085
set PORT=
for %%P in (8080 8081 8082 8083 8084 8085) do (
    if not defined PORT (
        netstat -ano | findstr /R /C:":%%P .*LISTENING" >nul
        if errorlevel 1 set PORT=%%P
    )
)

if not defined PORT (
    echo 错误: 8080-8085 端口均被占用，请先关闭占用程序后重试
    pause
    exit /b 1
)

if not "%PORT%"=="8080" (
    echo 注意: 8080 已被占用，本次自动改用 %PORT%
)
echo 访问地址: http://localhost:%PORT%
echo 启动应用...
java %JAVA_OPTS% -jar target\webGamelistOper-2.0.2.jar --server.port=%PORT%

pause