<div align="center">

<img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.webp" width="88" alt="Talkify" />

<h1>Talkify</h1>

<p><strong>把大模型声音装进你的阅读软件</strong></p>

<p>Android 系统级文字转语音引擎。在 Legado（开源阅读）、Google Play 图书等支持系统朗读的应用里，用喜欢的声音听书。</p>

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

1. **安装**：从 [Releases](https://github.com/LonePheasantWarrior/TalkifyTTS/releases/latest) 下载 APK。大多数手机选 `arm64-v8a`，32 位旧机选 `armeabi-v7a`，不确定就选 `universal`。
2. **设为默认引擎**：打开 Talkify，按引导完成权限设置，将系统「文字转语音」的默认引擎设为 Talkify。
3. **开始朗读**：在阅读软件里点「朗读」。默认使用微软 Azure，联网即可听，无需 API Key。

## 特性

| 能力 | 说明 |
|:---|:---|
| **切换声音** | 10 家云端语音服务可选。首页可临时试听不同音色，不改变阅读软件里的声音。 |
| **沉浸式朗读** | 为旁白、对白和人物分别配音。可按语言筛选，先试听再选用。 |
| **离线朗读** | 选择「本地模型」，首次下载约 200 MB。12 种中文音色，断网可用，朗读内容不上传。 |
| **长文朗读** | 边合成边播放，支持后台连续朗读。 |
| **风格调节** | 部分模型支持用一句话描述语气和节奏，例如「用舒缓、温柔的语气朗读」。 |

## 支持的供应商

除 Azure 外，云端服务需使用自己的账户凭据。点击供应商名称可前往控制台，费用和可用音色以账户权限及额度为准。

| 供应商 | 默认模型 | 音色与特点 |
|:---|:---|:---|
| 微软 Azure | `microsoft-tts` | 43 种多语种音色，无需密钥 |
| [火山引擎](https://console.volcengine.com/speech/new/setting/apikeys) | `doubao-seed-tts-3.0` | 69 种音色，支持风格指令，需开通 3.0 权限 |
| [腾讯云](https://console.cloud.tencent.com/cam/capi) | 由音色决定 | 61 种音色，需填写 AppID、SecretId 和 SecretKey |
| [阿里云百炼](https://bailian.console.aliyun.com/) | `qwen-audio-3.1-tts-flash` | 153 种音色，涵盖多语种与方言 |
| [小米 MiMo](https://api.xiaomimimo.com/) | `mimo-v2.5-tts` | 中英文音色，支持风格指令 |
| [MiniMax](https://platform.minimaxi.com/) | `speech-2.8-turbo` | 144 种音色，涵盖普通话、粤语、英语、日语和韩语 |
| [Google Gemini](https://aistudio.google.com/) | `gemini-3.8-flash-lite-tts` | 30 种预置音色，支持风格指令 |
| [OpenAI](https://platform.openai.com/api-keys) | `gpt-4o-mini-tts` | 13 种预置音色，支持自定义声音和兼容服务 |
| [Fish Audio](https://fish.audio/app/developers/get-started/) | `s3-pro-free` | 搜索公共和工作区音色 |
| [ElevenLabs](https://elevenlabs.io/app/developers/api-keys) | `eleven_v4_turbo` | 搜索账户可用音色，密钥需有音色读取和语音合成权限 |

**在线选声**：Fish Audio 和 ElevenLabs 填入 API Key 后，可按名称或音色 ID 查找，按语言筛选，选中后保存。下次可从「近期」直接切换，朗读仍需联网。

**自定义接口与模型**：Fish Audio 和 ElevenLabs 可从下拉列表选择模型，也可直接输入模型 ID。在「高级设置」中填写 API 基础地址，例如 `https://gateway.example/fish`，无需附加 `/v1/tts` 等接口路径。音色搜索和合成都会向该地址发送 API Key，请仅使用可信服务。清空相应字段即可恢复默认值。

**网络代理**：如无法直连 Google Gemini、OpenAI 或 Fish Audio，可在对应供应商的「高级设置」中选择 HTTP 或 SOCKS，填写主机和端口。Fish Audio 的代理也用于在线选声。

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
