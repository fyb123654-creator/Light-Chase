# Light Chase V3 云端联机

两部手机安装 `apk/Light-Chase-V3-Cloud.apk`，打开 **Light Chase Cloud**，保留 **MODE CLOUD** 和 **V3 FIELD**。房主点 **CREATE**，另一人点 **JOIN** 输入四位字母数字房间码。选不同角色，客人点 **READY**，房主点 **START** 进入场地绘制。可以分别使用移动网络。实地游戏仍需两人处于同一安全场地并对齐坐标。

云端调试包的应用 ID 为 `com.lightchase.game.cloud`，可与已有的 `com.lightchase.game` 并存。旧版只支持明文 WebSocket，无法直接使用这个云端入口。需要调试本地服务器时，把 HOST 和 PORT 改成电脑局域网 IP 和 8080。

## 服务

- 公网地址为 `wss://182.92.122.65:443/game`。安全组仅需为游戏开放 TCP 443。SSH 22 单独用于管理。
- Nginx 对 WebSocket 握手和并发连接限流，只转发 /game。Java 21 由 systemd 以 lightchase 用户运行，监听 127.0.0.1:8080，堆内存 128–512 MB。程序在 /opt/lightchase/current，配置副本见本目录。房间保存在内存中，重启会结束所有对局。
- 服务器使用自签 IP 证书。客户端仅在该云端地址使用随包提供的 lightchase-cloud.pem，证书有效期至 2028-12-11 20:40（北京时间）。在到期或更换 IP 前需协调更新 Nginx 证书、客户端内置公钥证书和 APK。私钥仅存服务器 /etc/lightchase/game.key。手机系统时间必须正确，普通浏览器不会信任这张证书。
- 这是课程测试服。房间码用于加入房间，没有账户鉴权。切勿在项目中存放管理密码或私钥。

## 验证及维护

在项目根目录使用 JDK 21 和 Android SDK 37 执行：

```sh
./gradlew -PcloudApk :app:assembleDebug :server:installDist checkJvm
cp app/build/outputs/apk/debug/app-debug.apk apk/Light-Chase-V3-Cloud.apk
java -cp 'server/build/install/server/lib/*' deploy/cloud/CloudSmoke.java
```

最后一条命令会在公网创建临时双人 FIELD 房间，测试选角、准备、进入绘图和预览同步，退出时释放房间。不要在有玩家的情况下重启服务。

```sh
systemctl status lightchase nginx
journalctl -u lightchase -n 60 --no-pager
systemctl restart lightchase
nginx -t && systemctl reload nginx
```

更新服务端时，将 installDist 的 server 目录内容上传至 /opt/lightchase/releases 下的新版本目录，确保所有者为 root 且 lightchase 可读，切换 current 软链接并重启 lightchase。保留旧目录便于回滚。重新启动后用上面的双人测试核对客户端和服务端是否匹配。

## 网络中断的边界

心跳每秒一次，3 秒无消息提示异常。云端的无消息超时为大厅 20 秒、绘图 30 秒、倒计时及对局 10 秒。等待连接恢复时只缓存最新的绘图预览，不重放过期位置。手机切换网络导致 TCP 连接真正关闭、应用退到后台、服务重启或超时退房后，当前版本不支持恢复原会话。AR 跟踪和定位漂移仍需两台真机在现场测试。
