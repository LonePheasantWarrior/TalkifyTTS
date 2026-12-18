# -*- coding: utf-8 -*-
"""豆包语音合成 3.0 HTTP 单向流式接口示例。

文档：https://docs.volcengine.com/docs/zh/doubao-voice/seed-tts-3-0-http-streaming
运行前安装依赖：pip install requests
"""
import base64
import json
import uuid

import requests

# ------------- 需要填写的参数 -------------
api_key = ""
voice_id = "multi_female_tuanzi_v3_uranus_bigtts"
text = "这是一段测试文本，用于测试豆包语音合成 3.0 HTTP 单向流式接口效果。"
output_path = "tts_test.pcm"

# 请求地址：voice_id 作为单个路径段
url = f"https://voice.cn-beijing.volces.com/api/v3/text-to-speech/{voice_id}/streaming"


def tts_http_stream(url, headers, payload, audio_save_path):
    audio_data = bytearray()
    with requests.post(url, headers=headers, json=payload, stream=True) as response:
        print("请求的 url:", url)
        print("响应状态码:", response.status_code)
        response.raise_for_status()
        for line in response.iter_lines(decode_unicode=True):
            if not line:
                continue
            event = json.loads(line)
            event_type = event.get("event")
            if event_type == "ready":
                print("session_id:", event.get("session_id"))
            elif event_type == "audio":
                chunk_audio = base64.b64decode(event.get("audio", ""))
                audio_data.extend(chunk_audio)
            elif event_type == "alignment":
                print("alignment:", event.get("text"))
            elif event_type == "final":
                print("合成结束:", event.get("reason"))
                break
            elif event_type == "error":
                print("合成失败:", event.get("error"))
                break

    if audio_data:
        with open(audio_save_path, "wb") as f:
            f.write(audio_data)
        print(f"文件保存在 {audio_save_path}，文件大小：{len(audio_data) / 1024:.2f} KB")


if __name__ == "__main__":
    headers = {
        "X-Api-Key": api_key,
        "Content-Type": "application/json",
        "X-Request-Id": str(uuid.uuid4()),
    }
    payload = {
        "text": text,
        "model_id": "doubao-seed-tts-3.0",
        "language_code": "zh",
        "output_format": {
            "format": "pcm",
            "sample_rate": 24000,
        },
        "voice_settings": {
            "speed": 1.0,
            "volume": 1.0,
            "pitch": 0,
        },
        "enable_markdown_filter": False,
        "enable_inline_tag": False,
    }
    tts_http_stream(url=url, headers=headers, payload=payload, audio_save_path=output_path)
