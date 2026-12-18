<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.webp" width="88" alt="Talkify" />

<h1>Talkify</h1>

<p><strong>把大模型声音装进你的阅读软件</strong></p>

<p>一款 Android 系统级 TTS 引擎。安装一次，即可在 Legado（开源阅读）、Google Play 图书等任意支持 TTS 的应用中，使用 10 家云端语音服务与本地离线音色朗读。</p>

<p>
  <a href="https://github.com/LonePheasantWarrior/TalkifyTTS/releases/latest"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-%E6%9C%80%E6%96%B0%E7%89%88%E6%9C%AC-4F6BFF?style=for-the-badge&logo=android&logoColor=white" alt="下载最新版本" /></a>
  <a href="https://gitee.com/LonePheasantWarrior/talkify/releases/latest"><img src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD-Gitee-C71D23?style=for-the-badge&logo=gitee&logoColor=white" alt="从 Gitee 下载" /></a>
  <a href="doc/%E5%BC%80%E5%8F%91%E6%8C%87%E5%8D%97.md"><img src="https://img.shields.io/badge/%E9%98%85%E8%AF%BB-%E5%BC%80%E5%8F%91%E6%96%87%E6%A1%A3-24292F?style=for-the-badge" alt="开发文档" /></a>
</p>

<p>
  <img src="https://img.shields.io/github/v/release/LonePheasantWarrior/TalkifyTTS?style=flat-square&label=release&color=4F6BFF" alt="Release" />
  <img src="https://img.shields.io/github/downloads/LonePheasantWarrior/TalkifyTTS/total?style=flat-square&label=downloads&color=4F6BFF&logo=github&logoColor=white" alt="GitHub Downloads" />
  <img src="https://img.shields.io/badge/License-MIT-4F6BFF?style=flat-square" alt="License" />
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 7.0+" />
  <img src="https://img.shields.io/badge/Kotlin-2.5-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Compose" />
</p>

</div>

<p align="center">
  <img src="doc/images/Screenshot_talkify.webp" width="280" alt="Talkify 主界面" />
</p>

## 三步开始

1. **安装**：从 [Releases](https://github.com/LonePheasantWarrior/TalkifyTTS/releases/latest) 下载 APK。绝大多数手机选 `arm64-v8a`，32 位旧机选 `armeabi-v7a`，模拟器选 `x86_64`，不确定选 `universal`。
2. **设为默认引擎**：打开 Talkify 跟随引导完成通知、后台运行等权限设置，并将它设为系统默认的「文字转语音」引擎。
3. **开始朗读**：在阅读软件里点击朗读即可。Azure 无需 API Key 即可使用；本地模型首次使用时引导下载（约 200 MB），下载后断网可用；其他供应商在 Talkify 中填入自己的 API Key 后即可切换。

## 特性

| 能力 | 说明 |
|:---|:---|
| **开箱即用** | Azure 43 种音色无需 API Key；本地模型下载后断网可用。 |
| **10 家云端语音服务** | 阿里云百炼、火山引擎、腾讯云、微软 Azure、MiniMax、小米 MiMo、Google Gemini、OpenAI、Fish Audio、ElevenLabs，随时切换。 |
| **本地离线合成** | ZipVoice-Distill（sherpa-onnx）内置 12 个中文音色，约 200 MB 按需下载，合成不上传、无调用费用。 |
| **沉浸式朗读** | 自动区分旁白、对白、应答，按角色分配音色，支持小说与对话稿。 |
| **流式低延迟** | 边合成边播放，长文分块预取；前台服务与权限引导保障后台连续朗读。 |
| **声音可控** | 自定义 API 地址、模型 ID 与自然语言风格指令；Google、OpenAI、Fish Audio 支持 HTTP / SOCKS 代理。 |

## 支持的供应商

| 供应商 | 默认模型 | 音色与特点 | 语言 |
|:---|:---|:---|:---|
| 微软 Azure | `microsoft-tts` | 43 种音色，无需 API Key | 中、英、日、韩、法、德、西等 |
| [火山引擎](https://console.volcengine.com/speech/new/setting/apikeys) | `doubao-seed-tts-3.0` | 69 种 3.0 音色，支持风格指令 | 中、英、粤 |
| [腾讯云](https://console.cloud.tencent.com/cam/capi) | 流式文本语音合成 | 61 种音色（超自然大模型 2.0 / 超自然 / 大模型 / 精品） | 中、英、粤（依音色） |
| [阿里云百炼](https://bailian.console.aliyun.com/) | `qwen-audio-3.1-tts-flash` | 153 种音色，多语种与方言 | 中、英、日、韩、法、德、西、俄、葡、泰、印尼、越南、马来、菲律宾、阿拉伯等及多方言 |
| [MiniMax](https://platform.minimaxi.com/) | `speech-2.8-turbo` | 32 kHz 高采样率，WebSocket 流式 | 中、英 |
| [小米 MiMo](https://api.xiaomimimo.com/) | `mimo-v2.5-tts` | OpenAI API 兼容 | 中、英 |
| [Google Gemini](https://aistudio.google.com/) | `gemini-3.8-flash-lite-tts` | 30 种预置音色，支持双接口规范 | 100+ 语言 |
| [OpenAI](https://platform.openai.com/api-keys) | `gpt-4o-mini-tts` | 13 种音色，风格指令，兼容第三方转接 | 中、英、日、韩、法、德、西等 |
| [Fish Audio](https://fish.audio/app/developers/get-started/) | `s3-pro-free` | 在线搜索公共和工作区音色，支持音色 ID 查询 | 中、英、日、韩、法、德、西等 |
| [ElevenLabs](https://elevenlabs.io/app/developers/api-keys) | `eleven_multilingual_v2` | 搜索账户可用音色，支持语言筛选与音色 ID 查询 | 中、英、日、韩、法、德、西等 |

点击供应商名称可前往控制台获取凭据。若无法直连 Google Gemini、OpenAI 或 Fish Audio，可在对应供应商的「高级设置」中选择 HTTP 或 SOCKS，填写代理主机和端口。各供应商独立设置。

**Fish Audio**：填写 API Key 后点击「浏览 Fish Audio 音色」。如需代理，先在「高级设置」填写参数，选声时立即生效；也可先保存配置，稍后选声。

- 「公共」和「工作区」支持按名称、语言筛选，也可以直接粘贴 32 位音色 ID。「中文」包含简体和繁体音色。
- 选好音色并保存配置后，再次选声会先打开「近期」，不必联网加载列表。首页试听沿用所选语言；切换到「全部语言」并选声保存即可取消筛选。首页临时试听其他音色不会改变默认朗读音色。
- 合成仍需联网。名称含 `free` 的模型排在最前，默认模型 `s3-pro-free` 使用免费额度；如需更高品质可切换 `s3-pro` 等使用 API 余额的模型。更换或清空密钥并保存后，原密钥下的近期音色会被清除。

**ElevenLabs**：填写具有音色读取和语音合成权限的 API Key，点击「浏览 ElevenLabs 音色」。从「全部」「个人」或「工作区」中搜索，也可直接粘贴区分大小写的音色 ID。选择音色并保存后，首页试听沿用语言筛选；再次选声可从「近期」快速切换。语言筛选只用于找音色，不会强制指定朗读语言。

**关于本地引擎**：ZipVoice-Distill（sherpa-onnx，int8，24 kHz）按句流式合成，模型约 200 MB，首次使用时由应用引导下载，不增加 APK 体积；下载源自动使用加速链路（GitHub：`ghfast.top` → `gh-proxy.com` → 源站；Hugging Face：`hf-mirror.com` → `huggingface.co`）。模型权重基于 Emilia 数据集训练（CC-BY-NC-4.0），仅供个人学习等非商业用途。

## 工程特点

- **分层清晰**：MVVM + Clean Architecture，`domain / service / infrastructure / ui` 单向依赖；云端供应商与本地引擎统一封装为标准 `TextToSpeechService`，扩展新供应商无需改动调用方。
- **现代技术栈**：Kotlin 2.5 · Jetpack Compose + Material 3 · OkHttp 4.12 · DataStore · sherpa-onnx 1.13.1（静态链接 ONNX Runtime）。
- **稳定可靠**：长文本分块流式合成与预取、前台服务保活、统一的系统通知与应用内提示体系、完整的权限与启动引导。
- **质量保障**：616 项纯 JVM 单元测试覆盖解析、存储、通知与合成链路；R8 混淆与资源压缩；发布前执行 16 KB 原生库页对齐检查；CI 自动构建并发布多 ABI APK。
- **兼容范围**：Android 7.0（API 24）至 Android 17（API 37）。

## 文档

- [用户手册](https://talkify.private-cloud.site)：安装、配置与使用说明
- [开发指南](doc/开发指南.md)：架构、关键流程、实现契约、扩展与发布
- [沉浸式朗读规则说明](doc/沉浸式朗读规则说明.md)：解析规则、示例与边界
- [Releases](https://github.com/LonePheasantWarrior/TalkifyTTS/releases)：版本记录与 APK 下载
- [Issues](https://github.com/LonePheasantWarrior/TalkifyTTS/issues)：问题反馈与功能建议

## 支持作者

如果 Talkify 对你有帮助，欢迎支持项目持续维护：

<p align="center">
  <img src="doc/images/alipay_1769136488503.webp" width="160" alt="支付宝赞赏码" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="doc/images/wechat_1769136466823.webp" width="160" alt="微信赞赏码" />
  <br/>
  <sub>支付宝 · 微信</sub>
</p>

## 许可证

代码以 [MIT License](LICENSE) 开源；第三方组件与模型素材许可见 [NOTICE.md](NOTICE.md)。ZipVoice 模型权重基于 Emilia 数据集（CC-BY-NC-4.0），仅供非商业用途。

<div align="center">
  <sub>如果 Talkify 让朗读变得更好听，欢迎点一个 Star 支持持续更新。</sub>
</div>
