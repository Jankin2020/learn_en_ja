# VoxCoach (learn_en_ja) – 接手说明

这是一个英语和日语口语陪练 Android App，参照 Voca AI 设计。仓库地址：github.com/Jankin2020/learn_en_ja。
用户用中文交流，手机是小米 K70（国行 ROM）。用户要求**不开代理**也能用；需要时可以开代理访问 Google。

## 当前进度（2026-12-07）
- 最新版本 **1.8**（`versionCode 12`），见 AndroidManifest.xml。跨客户端的进度记录在个人共享记忆 ai-memory（项目 `learn-en-ja`）。
- 1.8 离线识别（sherpa-onnx v2.0.3 + SenseVoice-Small int8）：
  - 识别模式 `Store.asrMode`（键 `asr_mode2`）：offline（默认）/ cloud / system。offline 在模型没下载时实际走系统识别（`Rec.effectiveMode`）。
    系统识别都失败时 `noRecognizer` 依次转离线、在线。离线和在线共用 App 自己录音 + `Vad` 的流程（`Rec.startRecord`），都会留 `last_take.wav`。
  - 模型用 **2024-07-17** 的 int8 导出（`model.int8.onnx` + `tokens.txt`，共 239549735 字节）。**不要换成 2025-09-09 版**：它日语只输出 `<|yue|>` 和汉字。
    语言必须固定（en / ja，不用自动检测），SenseVoice 只从识别器配置读语言，所以换语言要重建（`LocalAsr.get`）。桌面实测自读自评 en 99.8 / ja 99.6。
  - `ModelFetch`（纯 Java）：镜像顺序 ModelScope pengzhendong → ModelScope chriscrs → hf-mirror → huggingface；各镜像文件字节相同，`.part` 用 Range 续传、可跨镜像；
    20 秒内低于 150KB/s 换镜像；大小和 SHA-256 都对才改名，所以「文件存在且大小对」就等于校验过（`ModelFetch.ready`）。
  - `LocalAsr`（Android）：模型目录 `filesDir/asr/sensevoice-2024-07-17`；先 `loadLibrary("onnxruntime")` 再 `sherpa-onnx-jni`；单例识别器（约 250MB 内存），
    练习页打开时 `Rec.prepare` 预加载；下载状态是静态的，离开语音环境页下载也继续。
  - `src/com/k2fsa/sherpa/onnx/` 是 sherpa-onnx java-api 原样复制（Apache-2.0）；`LibraryLoader` 是自写的（原版用 java.nio.file，API 26+）。
    JNI 按字段名读配置类，**这些类不要改名或删字段**。
  - `build.sh` 第 0 步下载 sherpa-onnx Android 预编译包（固定版本 + SHA-256），把 arm64-v8a 的 `libonnxruntime.so`、`libsherpa-onnx-jni.so`
    （2026-12-08 起只打 64 位，APK 小约 8MB；32 位手机上 `LocalAsr.libOk()` 为 false，退回系统 / 在线识别；`ABIS` 环境变量可改回两种）
    放到 `lib/`（git 忽略）再打进 APK。
- 1.8 删掉的语音选项：英音 / 美音（`accent`）、在线 TTS（硅基流动 CosyVoice / OpenAI，旧的 `tts_mode=cloud` 读成 bundled）、系统引擎和音色手动选择、
  识别服务手动指定、Google 商店链接、配置指南。保留：内置离线音（默认）、Azure、系统引擎；离线 / 在线（只填硅基流动 Key）/ 系统识别。
- 1.8 界面参考 Echo-Loop 的浅色主题（`UI.java`）：背景 #F5F6FA、白色无边框卡片圆角 16、主色钢蓝 #3B6494、浅色底 #E3EBF7、胶囊按钮、
  标题居中的顶栏；首页改成「标题 + 语言分段切换 + 今日进度环卡片 + 主按钮 + 列表式入口」。
- 1.7 的思路参考了 Echo-Loop（github.com/echo-loop/Echo-Loop），**它是 AGPL，只借鉴思路，代码全部自写**。
- 1.7 学习流程：
  - 句子复习改用 FSRS-5（`Srs`，纯 Java，默认参数，目标记忆率 0.9）。跟读分数转评分：<60 重来、60–74 困难、75–89 良好、≥90 简单；
    「重来」10 分钟后到期，其余按整天排（上限 365 天）。状态存在 `srs_<lang>`（每句 `[S, D, last, due, reps, lapses]`）。
    每次出现某句只有**第一次**跟读计入（`PracticeActivity.srsDone`），再读不算。
  - `Store.dueSentences` 取代原来的 `weakSentences`（最近一次 <75 分）：按遗忘风险排序；1.7 之前打过分、还没有复习状态的句子，
    最近一次 <75 分仍算到期。主页磁贴、复习页、复习模式、`nextSentence` 的 30% 复习都用它。
  - 自动跟读（`Store.autoShadow`，跟读页顶部开关）：示范播完直接录音 → 评分 → 不到 85 分且不满 3 遍就再听再读，否则 3 秒后下一句；
    手动点播放、单词、录音对比都会让循环停在当前步骤（`autoToken`），下一次评分后继续。
  - 在线识别会把这次录音留在 `cacheDir/last_take.wav`（`Rec.lastTake()`），跟读结果卡片出现「▶ 听我读的」（先播自己的，再播示范）。
    系统识别拿不到录音，没有这个按钮。
- 1.7 识别：在线识别的有声检测抽成纯 Java 的 `Vad`（参考 Echo-Loop 的 AdaptiveVadThreshold 思路）：
  - 背景噪音 = 最近判为静音的帧（不含全零帧）的第 10 百分位；门槛 = 背景 + 8dB，限制在 [-48, -36.5] dBFS
    （1.6.2 的上限是 -28，环境稍吵时说话轻的人够不着）。
  - 只用于判断结束：帧接近全部帧的第 10 百分位、且最响处比它高 ≥12dB 时也算停顿，避免持续噪音让录音一直录到上限。
  - 最长录音按要读的句子估算（`Rec.start(lang, expectText, cb)`，12–30 秒；不传文本时 20 秒）。
  - 诊断：`Rec.diag()` 给出一行（系统识别：服务包名、音量峰值、是否听到开口、错误码；在线识别：背景、门槛、最响、有声帧、无信号帧）。
    在线识别「没检测到声音」的报错和「语音环境」的测英语/测日语结果都会带上它，结果文字可以复制。
    全部是全零帧时改报「麦克风没有任何信号」。
- 1.6.2：用户反馈跟读常报「没有检测到声音」。`Rec` 两处修改：
  - 在线识别的录音端点检测：背景噪音原来取开头 0.4 秒的**最大**音量（一开口或点击声就把门槛抬高），改成跳过前 2 帧后取**最小**音量；
    没触发检测但录到明显比背景响的声音时，照样送去识别，不再直接报错。
  - 系统识别：报 SPEECH_TIMEOUT、却从没回调 onBeginningOfSpeech、而 RMS 曾 ≥6 时（国行自带中文识别对英/日语的典型表现），
    自动模式下当作服务不支持该语言，换下一个服务或在线识别（前提是有可换的）。
- 1.6.1：`Speaker` 在 cloud / azure 模式下会用内置录音兜底——在线失败时改播内置录音并熔断 5 分钟（静态 `cloudDownUntil`）；
  Azure 音色等于 `AudioBank.VOICE_JA / VOICE_EN`（生成内置录音用的音色）时直接播内置录音。
- 1.6：内置示范录音全部换成 Azure 神经语音（日语 ja-JP-NanamiNeural、英语 en-US-AvaMultilingualNeural），
  用户试听后确认比硅基流动 CosyVoice2 和 Kokoro 都好。文件名（key）不变，App 代码没改。
- 1.5：「语音环境」页改成可折叠分组；硅基流动日语默认音色 claire。Release 用 `KEYSTORE_BASE64` 签名（2026-11-18 起）。
- 换内置录音的音色时，要同时改 `gen_voice_azure.py` 的默认音色和 `AudioBank.VOICE_*`。
- **待办**：1.4–1.8 都还**没有真机测试**（1.6.2、1.7 的识别修改、1.7 的自动跟读、1.8 的离线识别和新界面也要真机确认）。需要用户反馈：
  - 离线识别：模型下载速度（国内 ModelScope）、首次加载时间、识别耗时、内存。
  - 识别错误码 13 的自动切换。
  - 内置离线音的播放和变速（PlaybackParams）。

## 构建（不用 Gradle）
- 运行 `bash build.sh`，依次执行 aapt → javac → dx → zipalign → apksigner，产物是 `VoxCoach.apk`。
- 依赖：`apt install android-sdk-platform-23 aapt dalvik-exchange zipalign apksigner`、JDK 和 curl（第一次构建会下载 sherpa-onnx 预编译库）。
  Windows 上只想检查能否编译：从 dl.google.com 下载 `platform-23_r03.zip` 取出 android.jar，用 javac `-bootclasspath` 编译 `src`（R.java 手写一个桩）。
  Windows 下用 WSL，或者推送后用 GitHub Actions 构建（配置在 `ci/build.yml`）。
  `push_to_github.ps1` 会把 `ci/build.yml` 复制到 `.github/workflows/`。
- 推送：origin 是 SSH 别名 `git@github-jankin:Jankin2020/learn_en_ja.git`（2026-12-04 起；HTTPS 在国内经常被重置）。
  `push_to_github.ps1` 会按 origin 是 SSH 还是 HTTPS 给出不同的提示，HTTPS 时才做代理检测和令牌提示。
- 签名密钥是 `voxcoach.keystore`，密码 `voxcoach`。密钥只在本地，已被 .gitignore 排除。
  CI 里用 secret `KEYSTORE_BASE64` 签名，**丢了这个密钥就不能覆盖安装**。
- 每次发版：把 Manifest 的 `versionCode` 加 1，并修改 `versionName`。
  `push_to_github.ps1` 打 tag 前会检查：tag 格式 `v数字.数字…`、等于 `v` + versionName、tag 不存在、versionCode 大于上一个 `v*` tag 里的值；
  不满足就不打 tag（代码照常推送）。不在 build.sh 里自动加 versionCode：CI 在 main 和 tag 上都会构建，自动加会让两次构建版本号不同。
- `voxcoach.keystore` 只有本机一份（GitHub secret 读不回来），用户应把它作为附件备份到 Vaultwarden。

## 代码约定（重要）
- 编译时用的是 android-23 的 android.jar，所以：
  - **不能用 API 23 以上的接口**，确实要用就走反射，参考 `Rec.tryModelDownload`。
  - **不能用 lambda 和方法引用**，因为 dx 不支持。
  - 不用 AndroidX、不用 Kotlin，界面全部用 Java 代码写（工具类是 `UI.java`）。
- minSdk 23，targetSdk 34。
- 源码在 `src/com/xyb/voxcoach/`：

| 文件 | 作用 |
|---|---|
| `Scorer` | 发音评分：语音识别结果与原句逐词或逐假名对齐。纯 Java，可以在 JVM 上单测 |
| `Content` | 内置题库、对立词、场景。日语注音格式为 `{漢字\|かな}` |
| `Store` | SharedPreferences 存储，以及自适应逻辑 |
| `Speaker` | 播放示范音。来源有三种：bundled（内置离线录音，默认）、system、azure；没有内置录音时用 `ttsFallback`（system / azure）兜底 |
| `AudioBank` | 内置录音，key 为 `md5(lang\|text)` |
| `Rec` | 语音识别：离线 / 在线 / 系统。系统识别会自动选服务；遇到错误码 12、13 或网络错误会换服务，都失败再转离线、在线识别 |
| `LocalAsr`、`SenseVoice`、`ModelFetch` | 离线识别：Android 侧的状态和单例识别器；sherpa-onnx 封装（纯 Java）；模型下载器（纯 Java，可在 JVM 上测） |
| `Vad` | App 自己录音（离线 / 在线识别）时的有声检测（100ms 帧，dBFS）。纯 Java，可以在 JVM 上单测 |
| `Srs` | FSRS-5 间隔复习调度。纯 Java，可以在 JVM 上单测 |
| `CloudAudio` | Azure TTS，以及 OpenAI 兼容的 /audio/transcriptions（在线识别） |
| `AiClient` | 调用 OpenAI 兼容的对话接口 |
| `PackSync`、`PacksActivity` | 内容库：订阅 `content_packs/index.json`，默认地址是 jsDelivr 镜像 |
| 各个 `*Activity` | 界面：主页、跟读、听写、听辨、对话、五十音、复习、设置、语音环境、内容库 |

## 内容与语音资源
- `content_packs/` 下有 6 个场景包和 `index.json`。
  修改某个包时，要把包文件和 index 里的 `version` 都加 1，App 才会检测到更新。
  推送后可以通过 purge.jsdelivr.net 刷新 CDN 缓存。
- `assets/voice/` 下有 903 条 mp3，1.6 起用 Azure 生成（日语 Nanami，英语 Ava）。
  新增内容时：先用 `tools/voicegen/manifest.py` 生成清单，再用 `gen_voice_azure.py` 合成到 `out_azure/`（断点续跑，免费档每 3 秒一条），
  核对后复制进 `assets/voice/`。Key 用环境变量 `AZURE_SPEECH_KEY` 或运行时输入，**不要写进仓库**。
  依赖：`tools/voicegen/.venv`（`pip install pyopenjtalk-plus`）；生成试听页时用 `--sample`。
  合成规则：日语句子发原文，只有 OpenJTalk 读法与注音不一致的词才用 `<sub alias>`（带送假名比较，は/へ 按 ワ/エ 算）；
  英语一律包 `<lang xml:lang='en-US'>`（多语言音色会把单独的 a/i/me 认成别的语言），单独的 `i` 合成为 `I`，单独的 `a` 用音标 /eɪ/。
  旧的 `gen_voice.py`（Kokoro）保留作免费备选。
  新场景包可以加上 `"audio": "audio/"` 字段，再把录音放到 `content_packs/audio/<key>.mp3`，App 安装场景包时会自动下载。
- 新增日语句子时，要用 Scorer 自测：注音里不能残留汉字，自己读自己的评分应该 ≥95。
