<img src="doc/images/Screenshot_talkify.webp" align="right" width="25%" alt="Talkify Screenshot" style="margin-left: 20px; margin-bottom: 20px; border-radius: 8px;">

# Talkify

**云端大模型 + 本地 AI 驱动的 Android TTS 引擎**

Talkify 把多家云端语音合成服务与本地离线引擎封装为标准的 Android TTS 接口，供系统和任意支持 TTS 的阅读软件调用。

<p>
  <img src="https://img.shields.io/badge/Language-Kotlin-7f52ff?style=flat-square&logo=kotlin" alt="Kotlin"/>
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?style=flat-square&logo=jetpackcompose" alt="Compose"/>
  <img src="https://img.shields.io/badge/Material-Design%203-6200EE?style=flat-square&logo=materialdesign" alt="Material 3"/>
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=flat-square&logo=android" alt="Android"/>
</p>

<br clear="both"/>

## 核心特性

- **多供应商**：内置阿里云百炼（通义千问）、火山引擎、腾讯云、微软 Azure、MiniMax、小米 MiMo、Google Gemini TTS、OpenAI，可随时切换。
- **本地离线合成**：内置 ZipVoice 本地 AI 引擎与 12 个中文音色，无需 API Key，模型下载后断网可用。
- **自定义配置**：支持为每个供应商自定义 API 地址与模型 ID；Google、OpenAI 额外支持 HTTP/SOCKS 代理。
- **风格指令**：用一句自然语言控制情感、语调与语速（小米 MiMo、Google Gemini TTS、OpenAI）。
- **沉浸式朗读**：按台词符号、人物名称与别名为小说/对话稿区分旁白、对白、应答及角色音色（详见 [沉浸式朗读规则说明](doc/沉浸式朗读规则说明.md)）。
- **流式合成**：流式传输音频，降低首字延迟；支持长文本分块预取。
- **稳定后台**：权限引导（网络、通知、电池优化）与前台服务保障后台连续朗读。
- **现代界面**：Jetpack Compose + Material 3。

## 支持的供应商

| 默认模型 | 供应商 | 语言 | 特点 |
|:---:|:---|:---|:---|
| **microsoft-tts** | Azure | 中、英、日、韩、法、德、西等 | 45 种音色，无需 API Key |
| **seed-tts-2.0** | 火山引擎 | 中、英 | 多场景音色，人声自然 |
| **tencent-tts** | 腾讯云 | 中、英 | 48 种音色（超自然/大模型/精品） |
| **qwen3-tts-flash** | 阿里云百炼 | 中、英、日、韩、德、法、西等 | 48 种音色，多语种 |
| **speech-2.8-turbo** | MiniMax | 中、英 | 32 kHz 高采样率，WebSocket 流式 |
| **mimo-v2.5-tts** | 小米 | 中、英 | OpenAI API 兼容 |
| **gemini-3.8-flash-lite-tts** | Google | 100+ 语言 | 30 种预置音色，支持 interactions / generateContent 双接口规范 |
| **gpt-4o-mini-tts** | OpenAI | 中、英、日、韩、法、德、西等 | 13 种音色，支持风格指令，兼容第三方转接平台 |

## 本地 AI 语音合成

无需 API Key，模型下载完成后可离线朗读。

- **引擎**：ZipVoice-Distill（sherpa-onnx，int8 量化，24 kHz），按句流式合成；12 个内置中文音色（女声、男声、解说等）。
- **下载**：模型约 200 MB，首次使用时由应用引导下载，不增加 APK 体积；GitHub 资源自动使用加速链路（`ghfast.top` → `gh-proxy.com` → 源站），HF 资源使用 `hf-mirror.com` → `huggingface.co`。
- **隐私**：合成在设备端完成，无网络请求、无调用费用。

> **许可说明**：ZipVoice 模型权重基于 Emilia 数据集训练（CC-BY-NC-4.0），本地合成能力仅供个人学习等非商业用途。

## 技术栈

- **语言**：Kotlin 2.5.0
- **架构**：MVVM + Clean Architecture
- **UI**：Jetpack Compose（BOM 2026.12.00）+ Material 3
- **网络**：OkHttp 4.12.0
- **本地推理**：sherpa-onnx 1.13.1（ONNX Runtime，CPU int8）+ ZipVoice-Distill
- **兼容范围**：Android 7.0（API 24）至 Android 17（API 37）

## 快速开始

### 供应商准备

> Azure 与本地模型无需配置，开箱即用；本地模型需先在应用内下载。

1. **火山引擎**：在[控制台](https://console.volcengine.com/speech/new/setting/apikeys)申请 API Key。
2. **腾讯云**：在[控制台](https://console.cloud.tencent.com/cam/capi)获取 AppID、SecretID、SecretKey。
3. **阿里云百炼**：在[控制台](https://bailian.console.aliyun.com/)申请 API Key。
4. **MiniMax**：在[控制台](https://platform.minimaxi.com/)申请 API Key。
5. **小米 MiMo**：在[控制台](https://api.xiaomimimo.com/)申请 API Key。
6. **Google Gemini TTS**：在 [Google AI Studio](https://aistudio.google.com/) 获取 API Key；中国大陆无法直连，可在应用内配置 HTTP/SOCKS 代理或自定义 API 地址。
7. **OpenAI**：在 [OpenAI Platform](https://platform.openai.com/api-keys) 申请 API Key；支持自定义 BaseURL 以对接兼容转接平台。

### 构建

需要 JDK 17+ 与 Android SDK 37。

```bash
git clone https://github.com/LonePheasantWarrior/TalkifyTTS.git
cd TalkifyTTS

./gradlew testDebugUnitTest   # 单元测试
./gradlew lintDebug           # Lint
./gradlew assembleDebug       # 调试包
./gradlew assembleRelease     # 正式包（R8 + 资源压缩）
```

产物位于 `app/build/outputs/apk/`，文件名为 `Talkify-v<版本>-<abi>[-debug].apk`。

### 推荐搭配

- **Legado / 开源阅读**（社区分支仍可使用）
- [Google Play 图书](https://play.google.com/store/apps/details?id=com.google.android.apps.books)

## 文档

- [开发指南](doc/开发指南.md)：架构、关键流程、实现契约、扩展与发布门禁
- [沉浸式朗读规则说明](doc/沉浸式朗读规则说明.md)：沉浸式朗读的解析规则、示例与边界

## 支持作者

<table>
  <tr>
    <td style="text-align: center;">
      <img src="doc/images/alipay_1769136488503.webp" width="200" alt="支付宝"/>
      <br>支付宝
    </td>
    <td style="text-align: center;">
      <img src="doc/images/wechat_1769136466823.webp" width="200" alt="微信"/>
      <br>微信
    </td>
  </tr>
</table>

## 许可证

项目代码以 [MIT License](LICENSE) 发布。第三方依赖与模型资产的许可信息见 [NOTICE.md](NOTICE.md)；ZipVoice 模型权重训练自 Emilia 数据集（CC-BY-NC-4.0），仅供非商业用途。

## 致谢

- [Trae](https://www.trae.cn)
- [CodeBuddy](https://www.codebuddy.cn)
- [Gemini CLI](https://geminicli.com)
- [DeepSeek](https://platform.deepseek.com)
- [MiniMax](https://www.minimaxi.com)
- [Gemini](https://deepmind.google/models/gemini)
