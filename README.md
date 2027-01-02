<div align="center">

# WB Checkin

Minimal Android client for **WorkBuddy daily check-in & cat travel dispatch**.

Multi-account · Exact daily schedule · Built-in login · Light & dark

![Platform](https://img.shields.io/badge/Android-8.0%2B-111111?style=flat-square&logo=android&logoColor=white)
![Version](https://img.shields.io/badge/version-1.3-111111?style=flat-square)
![License](https://img.shields.io/badge/license-MIT-111111?style=flat-square)

[English](#english) · [中文](#chinese)

<p>
  <img src="docs/main-light.png" width="300" alt="Light theme" />
  &nbsp;&nbsp;
  <img src="docs/main-dark.png" width="300" alt="Dark theme" />
</p>

</div>

---

<a id="english"></a>

## English

### What is this?

**WB Checkin** is a tiny, dependency-free Android app that signs in to [WorkBuddy](https://www.workbuddy.cn) every day for you: it completes the daily check-in, sends your cat buddy on a trip, and claims the reward when the buddy is back. Built for people who use one or several accounts and would rather not tap through it by hand every morning.

The whole app is plain Java with no third-party libraries and no Gradle — just `aapt2`, `javac`, `d8` and `apksigner`.

### Features

- **Daily check-in** — completes the meter check-in and reports your streak.
- **Cat travel dispatch** — adopts a buddy when needed, sends it to the ancient town inn, claims rewards on arrival and respects the daily limit.
- **Multi-account** — add any number of accounts; every run walks through all of them and reports a per-account result.
- **Built-in login** — sign in inside the app (WeChat, phone, QR scan) and the login cookie is captured automatically; pasting a cookie by hand is supported as a fallback.
- **Exact daily schedule** — an `AlarmManager` exact alarm starts a foreground service with a wake lock; the schedule re-arms itself after a reboot, time change or timezone change. Android 14+ denies the exact-alarm permission by default, so the app asks for it on launch and links straight to the system page.
- **Missed-run catch-up** — if the chosen time has already passed today and nothing has run yet (alarm delayed, cleared by the system, or the app was opened right before an inexact alarm fired), opening the app — or a reboot / app update — runs the missed check-in automatically.
- **Idempotent by design** — the server state decides what to do: already checked in? skip. Already traveling? wait. Reward ready? claim. Daily limit reached? skip.
- **Light & dark** — follows the system by default, or pin light / dark from the header.
- **Minimal UI** — black, white and nothing else; every color is drawn in code.

### How it works

| Step | What happens |
| --- | --- |
| **Login** | `LoginActivity` opens the official workbuddy.cn login page in a WebView, removes the WebView UA marker and captures the `session` / `session_2` cookies as soon as the page leaves `/login`. A QR mode (desktop UA + zoomed viewport) is available for scanning with WeChat. |
| **Scheduling** | `Scheduler` registers an exact `RTC_WAKEUP` alarm at the chosen `HH:mm`. `AlarmReceiver` arms the next day and starts `RunService`. If Android 12+ refuses to start a foreground service from the background, it falls back to `goAsync()` with a wake lock. |
| **Execution** | For each account: read check-in status → check in when needed → ensure buddy agreement and adoption → run the travel state machine (`idle → traveling → arrived`) → claim the reward on arrival → depart again if allowed. |
| **Storage** | Accounts, cookies, settings and the last 60 log lines live only in `SharedPreferences` on the device. |

### Project structure

```
src/com/wbcheckin/app/
  Api.java             HTTP client for the workbuddy.cn endpoints
  Runner.java          per-account check-in + travel state machine
  Scheduler.java       exact daily alarm and rescheduling
  RunService.java      foreground service that runs every account
  AlarmReceiver.java   alarm entry point (goAsync fallback)
  BootReceiver.java    re-arms after boot, time or timezone changes
  LoginActivity.java   in-app WebView login & cookie capture
  MainActivity.java    minimal home screen
  Store.java           SharedPreferences storage
  Ui.java              light/dark palettes and view helpers
res/                   theme, colors, adaptive icon, vector drawables
build.sh               Gradle-free build & sign script
```

### Install

Download [`WBCheckin-v1.3.apk`](https://github.com/Caspet-qwq/wb-checkin/raw/main/dist/WBCheckin-v1.3.apk) (or grab it from [Releases](https://github.com/Caspet-qwq/wb-checkin/releases/latest)), copy it to your phone and allow installing from unknown sources. The APK is signed (v2 + v3). SHA-256: `aef5deb0da73b5ea99ea610d129ff1fd253457e064c1f4260de20a3c6c17ffb0`.

> Requires Android 8.0 (API 26) or newer.

### First run

1. Open the app and tap **+ Add** on the right of the Accounts section.
2. Log in inside the page (WeChat / QR / phone), or tap **Paste cookie** at the bottom and paste a `session=…` cookie copied from your desktop browser.
3. Clear the two orange hints on the schedule card:
   - **Alarms & reminders** — tap the hint, allow it on the system page (Android 12+).
   - **Battery optimization** — tap the hint and choose *Allow*, so the system does not kill the app before the alarm fires.
4. Pick your daily time, turn the switch on, then tap **Run now** once to test.
5. On some OEM ROMs (Xiaomi, Huawei, OPPO, vivo, Honor…) also allow auto-start or “unrestricted” background activity in system settings.

### Permissions

| Permission | Why it is needed |
| --- | --- |
| `INTERNET` | Calls the workbuddy.cn APIs and loads the login page. |
| `POST_NOTIFICATIONS` | Shows the result notification; requested at first launch on Android 13+. |
| `SCHEDULE_EXACT_ALARM` | Fires at the exact minute you chose. A hint on the schedule card links to the system page; without it the alarm still fires, but inexact. |
| `RECEIVE_BOOT_COMPLETED` | Restores the schedule after a reboot. |
| `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Keeps the run alive while it talks to the server. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Asks the system to keep the app out of battery restrictions; one tap from the schedule card. |

### Build from source

Requirements: JDK 17+, Android SDK with build-tools 37.x and platform `android-37` (any recent build-tools / platform works if you point the variables at it), Git Bash or any POSIX shell.

```bash
git clone https://github.com/Caspet-qwq/wb-checkin.git
cd wb-checkin
bash build.sh
# -> out/WBCheckin-v1.3.apk
```

Optional environment overrides: `ANDROID_SDK`, `BUILD_TOOLS`, `ANDROID_JAR`, `JDK_HOME`, `KEYSTORE`, `KEYSTORE_PASS`, `KEYSTORE_ALIAS`, `VERSION_CODE`, `VERSION_NAME`. If `keystore/wbcheckin.jks` does not exist the script generates a fresh PKCS12 key with the default alias and password, so the APK is immediately installable — change them (`KEYSTORE_PASS=…`) for anything you distribute.

### Privacy

- No analytics, no telemetry, no backend of its own.
- Cookies never leave the device except as `Cookie` headers sent to `www.workbuddy.cn`.
- Logs stay local (max 60 entries) and contain account names, never cookies.

### Notes & limitations

- This is an **unofficial** project, not affiliated with WorkBuddy or Tencent. The endpoints were derived from public observation and may change; if they do, update `Api.java`.
- The built-in login page is the official web page and keeps its own light appearance so verification widgets and QR codes stay intact.
- Enterprise accounts without the personal growth program may not have these activities.
- Force-stopping the app in system settings cancels all alarms until the app is opened again — that is Android behaviour.
- Exact alarms can be delayed under extreme battery savers or aggressive OEM power management. If the app is force-stopped (or frozen by an OEM “app freeze” feature) its alarms and jobs are cancelled by the system; open the app again to restore them, and allow auto-start / background activity on ColorOS, MIUI, HyperOS, OriginOS and similar ROMs.
- Without the “Alarms & reminders” permission the alarm falls back to an inexact one (up to a 1-hour window), which is why the app prompts for it; if that window is missed, the catch-up above covers it the next time the app opens.

### License

[MIT](LICENSE) © 2026 Caspet-qwq

---

<a id="chinese"></a>

## 中文

### 这是什么

**WB 签到（WB Checkin）** 是一个极简、零依赖的 Android 应用：每天自动帮你完成 [WorkBuddy](https://www.workbuddy.cn) 的每日签到，派出猫猫去旅行，并在猫猫到达后领取奖励。适合有一个或多个账号、不想每天早上手动点一遍的人。

全部使用原生 Java 编写，不依赖任何第三方库，也不需要 Gradle —— 只需要 `aapt2`、`javac`、`d8` 和 `apksigner`。

### 功能

- **每日签到**：完成每日签到并显示连签天数。
- **猫猫旅行派遣**：未领养时自动同意协议并领养，派往古镇客栈，到达后领取奖励，自动遵守每日上限。
- **多账号**：数量不限，每次执行逐个处理，并给出每个账号的独立结果。
- **内置登录**：在应用内直接登录（微信、手机号、扫码），自动抓取登录态；也支持手动粘贴 Cookie 兜底。
- **精确每日定时**：`AlarmManager` 精确闹钟唤醒前台服务并持有唤醒锁；开机、改时间、换时区后自动重排。Android 14+ 默认拒绝精确闹钟权限，应用会在启动时主动引导开启并直达系统授权页。
- **漏执行自动补跑**：如果今天设定的时间已过、而今天还一次都没跑过（闹钟被延迟、被系统清掉，或在非精确闹钟触发前打开应用），打开应用、开机或覆盖安装后会自动补执行当天的签到与派遣。
- **幂等执行**：由服务端状态决定动作 —— 已签到就跳过、旅行中就等待、奖励可领就领取、达到上限就跳过。
- **明暗双主题**：默认跟随系统，也可在标题栏手动固定浅色 / 暗色。
- **极简界面**：只有黑与白，所有配色由代码绘制。

### 工作原理

| 环节 | 说明 |
| --- | --- |
| **登录** | `LoginActivity` 用 WebView 打开 workbuddy.cn 官方登录页，去掉 WebView 的 UA 标记，页面离开 `/login` 后自动抓取 `session` / `session_2` Cookie。另提供扫码模式（桌面 UA + 缩放视口），方便用微信扫一扫。 |
| **定时** | `Scheduler` 按设定的 `HH:mm` 注册精确 `RTC_WAKEUP` 闹钟；`AlarmReceiver` 负责排下一天并启动 `RunService`；Android 12+ 后台不允许启动前台服务时自动降级为 `goAsync()` + 唤醒锁执行。 |
| **执行** | 每个账号依次：查签到状态 → 需要时签到 → 确保领养猫猫 → 执行旅行状态机（`idle → traveling → arrived`）→ 到达领奖 → 允许时再次派遣。 |
| **存储** | 账号、Cookie、设置和最近 60 条日志只保存在本机 `SharedPreferences` 中。 |

### 项目结构

```
src/com/wbcheckin/app/
  Api.java             workbuddy.cn 接口封装
  Runner.java          单账号签到 + 旅行状态机
  Scheduler.java       每日精确闹钟与重排
  CatchUp.java         漏执行判定（补跑）
  Trigger.java         启动执行服务与 goAsync 降级
  RunService.java      执行全部账号的前台服务
  AlarmReceiver.java   闹钟入口（含 goAsync 降级）
  BootReceiver.java    开机 / 改时间 / 换时区后重排
  LoginActivity.java   内置 WebView 登录与 Cookie 抓取
  MainActivity.java    极简主界面
  Store.java           本机存储
  Ui.java              明暗配色与视图工具
res/                   主题、颜色、自适应图标、矢量图
build.sh               无 Gradle 构建与签名脚本
```

### 安装

下载 [`WBCheckin-v1.3.apk`](https://github.com/Caspet-qwq/wb-checkin/raw/main/dist/WBCheckin-v1.3.apk)（或从 [Releases](https://github.com/Caspet-qwq/wb-checkin/releases/latest) 获取），传到手机后允许「未知来源」安装即可。APK 已签名（v2 + v3），SHA-256：`aef5deb0da73b5ea99ea610d129ff1fd253457e064c1f4260de20a3c6c17ffb0`。

> 需要 Android 8.0（API 26）及以上。

### 首次使用

1. 打开应用，点账号区右侧的 **+ 添加**。
2. 在页面内完成登录（微信 / 扫码 / 手机号），或点底部 **粘贴 Cookie**，粘贴从电脑浏览器复制的 `session=…`。
3. 清掉定时卡片上的两条橙色提示：
   - **闹钟和提醒**：点击提示，在系统页面允许（Android 12+）。
   - **电池优化**：点击提示并选择允许，避免应用在闹钟触发前被系统回收。
4. 设置每日时间、打开开关，再点一次 **一键执行** 验证。
5. 部分厂商系统（小米、华为、OPPO、vivo、荣耀等）还需要在系统设置里允许「自启动」或「无限制」后台运行。

### 权限说明

| 权限 | 用途 |
| --- | --- |
| `INTERNET` | 调用 workbuddy.cn 接口、加载登录页。 |
| `POST_NOTIFICATIONS` | 展示执行结果通知；Android 13+ 首次启动时请求。 |
| `SCHEDULE_EXACT_ALARM` | 按设定的分钟准点触发；定时卡片有提示可跳转系统授权页，未授权时仍会触发但可能延迟。 |
| `RECEIVE_BOOT_COMPLETED` | 重启后恢复定时。 |
| `WAKE_LOCK`、`FOREGROUND_SERVICE`、`FOREGROUND_SERVICE_DATA_SYNC` | 执行期间保持运行。 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 申请加入电池优化白名单，定时卡片一键跳转。 |

### 从源码构建

环境：JDK 17+、Android SDK（build-tools 37.x 与 `android-37` 平台，其他较新版本也可用，改环境变量指向即可）、Git Bash 或任意 POSIX shell。

```bash
git clone https://github.com/Caspet-qwq/wb-checkin.git
cd wb-checkin
bash build.sh
# -> out/WBCheckin-v1.3.apk
```

可选环境变量：`ANDROID_SDK`、`BUILD_TOOLS`、`ANDROID_JAR`、`JDK_HOME`、`KEYSTORE`、`KEYSTORE_PASS`、`KEYSTORE_ALIAS`、`VERSION_CODE`、`VERSION_NAME`。若 `keystore/wbcheckin.jks` 不存在，脚本会用默认别名与口令自动生成一份 PKCS12 密钥，保证 APK 立即可安装；对外分发前请用 `KEYSTORE_PASS=…` 换成自己的口令。

### 隐私

- 无统计、无遥测、没有自己的后端。
- Cookie 只会在请求 `www.workbuddy.cn` 时作为 `Cookie` 头发送，不会发往其他任何地方。
- 日志仅保存在本机（最多 60 条），只包含账号名，不包含 Cookie。

### 说明与限制

- 本项目为**非官方**作品，与 WorkBuddy、腾讯无关。接口来自公开观察，随时可能变动；如有变动请更新 `Api.java`。
- 内置登录页是官方网页，保留原本的浅色外观，以免影响安全验证组件与二维码识别。
- 未开通个人成长体系的企业账号可能没有这些活动。
- 在系统设置里「强行停止」应用会清空全部闹钟，需要重新打开一次应用，这是 Android 的系统行为。
- 极端省电模式或激进的厂商电源管理可能推迟精确闹钟。如果应用被「强行停止」或被厂商的「应用速冻」冻结，系统会清空它的闹钟；重新打开一次应用即可恢复，并建议在 ColorOS / MIUI / HyperOS / OriginOS 等系统中允许自启动与后台活动。
- 没有「闹钟和提醒」权限时会退化为非精确闹钟（最长 1 小时窗口），所以应用会主动引导授权；若这个窗口也错过了，下次打开应用会自动补跑。

### 许可

[MIT](LICENSE) © 2026 Caspet-qwq
