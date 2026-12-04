# VoxCoach (learn_en_ja) – 接手说明

这是一个英语和日语口语陪练 Android App，参照 Voca AI 设计。仓库地址：github.com/Jankin2020/learn_en_ja。
用户用中文交流，手机是小米 K70（国行 ROM）。用户要求**不开代理**也能用；需要时可以开代理访问 Google。

## 当前进度（2026-12-03）
- 最新版本 **1.6.2**（`versionCode 10`），见 AndroidManifest.xml。跨客户端的进度记录在个人共享记忆 ai-memory（项目 `learn-en-ja`）。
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
- **待办**：1.4–1.6.2 都还**没有真机测试**（1.6.2 的识别修改也要真机确认）。需要用户反馈：
  - 识别错误码 13 的自动切换。
  - 内置离线音的播放和变速（PlaybackParams）。

## 构建（不用 Gradle）
- 运行 `bash build.sh`，依次执行 aapt → javac → dx → zipalign → apksigner，产物是 `VoxCoach.apk`。
- 依赖：`apt install android-sdk-platform-23 aapt dalvik-exchange zipalign apksigner` 和 JDK。
  Windows 下用 WSL，或者推送后用 GitHub Actions 构建（配置在 `ci/build.yml`）。
  `push_to_github.ps1` 会把 `ci/build.yml` 复制到 `.github/workflows/`。
- 推送：origin 是 SSH 别名 `git@github-jankin:Jankin2020/learn_en_ja.git`（2026-12-04 起；HTTPS 在国内经常被重置）。
  `push_to_github.ps1` 会按 origin 是 SSH 还是 HTTPS 给出不同的提示，HTTPS 时才做代理检测和令牌提示。
- 签名密钥是 `voxcoach.keystore`，密码 `voxcoach`。密钥只在本地，已被 .gitignore 排除。
  CI 里用 secret `KEYSTORE_BASE64` 签名，**丢了这个密钥就不能覆盖安装**。
- 每次发版：把 Manifest 的 `versionCode` 加 1，并修改 `versionName`。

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
| `Speaker` | 播放示范音。来源有四种：bundled（内置离线录音，默认）、system、cloud、azure；没有内置录音时用 `ttsFallback` 兜底 |
| `AudioBank` | 内置录音，key 为 `md5(lang\|text)` |
| `Rec` | 语音识别。系统识别会自动选服务；遇到错误码 12、13 或网络错误会换服务，都失败再转在线识别 |
| `CloudAudio` | OpenAI 兼容的 /audio 接口，以及 Azure TTS |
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
