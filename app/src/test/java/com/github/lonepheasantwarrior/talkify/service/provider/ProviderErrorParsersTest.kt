package com.github.lonepheasantwarrior.talkify.service.provider

import org.junit.Assert.assertEquals
import org.junit.Test

class ProviderErrorParsersTest {

    // ---- Volcengine ----

    @Test
    fun `volcengine explains missing seed tts resource grant`() {
        val body = """{"error":{"message":"[resource_id=volc.seedtts3.default] requested resource not granted"}}"""
        assertEquals("火山引擎资源未授权：请检查当前 API Key 是否已开通豆包语音合成 3.0", VolcengineErrorParser.parse(body))
    }

    @Test
    fun `volcengine parses error event message`() {
        val body = """
            {"event":"error","error":{"type":"authentication_error","code":"invalid_api_key","message":"API key is invalid","param":null,"request_id":"req-1"}}
        """.trimIndent()
        assertEquals("API key is invalid", VolcengineErrorParser.parse(body))
    }

    @Test
    fun `volcengine maps error codes without message`() {
        val auth = """{"event":"error","error":{"type":"authentication_error","code":"invalid_api_key","message":"","param":null,"request_id":"req-1"}}"""
        assertEquals(
            "认证失败：请检查 API Key 是否正确 (code: invalid_api_key)",
            VolcengineErrorParser.parse(auth)
        )

        val rateLimit = """{"event":"error","error":{"type":"rate_limit_error","code":"rate_limit_exceeded","message":"","param":null,"request_id":"req-2"}}"""
        assertEquals(
            "请求过于频繁，请稍后重试 (code: rate_limit_exceeded)",
            VolcengineErrorParser.parse(rateLimit)
        )

        val voiceNotFound = """{"event":"error","error":{"type":"not_found","code":"voice_not_found","message":"","param":null,"request_id":"req-3"}}"""
        assertEquals(
            "音色不存在：请检查所选音色 (code: voice_not_found)",
            VolcengineErrorParser.parse(voiceNotFound)
        )
    }

    @Test
    fun `volcengine maps error type when code absent`() {
        val body = """{"event":"error","error":{"type":"payment_required","message":""}}"""
        assertEquals("余额不足：请充值后再试", VolcengineErrorParser.parse(body))
    }

    @Test
    fun `volcengine unknown error code falls back with code`() {
        val body = """{"event":"error","error":{"type":"unknown_type","code":"unknown_code","message":""}}"""
        assertEquals("语音合成失败 (code: unknown_code)", VolcengineErrorParser.parse(body))
    }

    @Test
    fun `volcengine falls back to generic message for invalid json or missing error object`() {
        assertEquals("语音合成失败", VolcengineErrorParser.parse("not-a-json"))
        assertEquals("语音合成失败", VolcengineErrorParser.parse("""{"event":"error"}"""))
        assertEquals("语音合成失败", VolcengineErrorParser.parse("""{"error":{"type":"unknown_type","message":""}}"""))
    }

    // ---- Google ----

    @Test
    fun `google parses message with status hint`() {
        val body = """{"error":{"code":429,"message":"quota exceeded","status":"RESOURCE_EXHAUSTED"}}"""
        assertEquals("quota exceeded（配额已用尽或请求过于频繁，请稍后重试）", GoogleErrorParser.parse(body))
    }

    @Test
    fun `google maps auth error without message`() {
        val body = """{"error":{"code":401,"status":"UNAUTHENTICATED"}}"""
        assertEquals("语音合成失败：认证失败：请检查 API Key 是否正确", GoogleErrorParser.parse(body))
    }

    @Test
    fun `google not found error includes address hint`() {
        val body = """{"error":{"code":404,"status":"NOT_FOUND"}}"""
        assertEquals("语音合成失败：接口或模型不存在：请检查 API 地址与模型 ID", GoogleErrorParser.parse(body))
    }

    @Test
    fun `google falls back to generic message for invalid json`() {
        assertEquals("语音合成失败", GoogleErrorParser.parse("not-a-json"))
    }

    @Test
    fun `google falls back to generic message without error object`() {
        assertEquals("语音合成失败", GoogleErrorParser.parse("""{"foo":1}"""))
    }

    // ---- MiniMax ----

    @Test
    fun `minimax maps known status codes`() {
        assertEquals("鉴权失败，请检查 API Key", MiniMaxErrorParser.parse(1004, ""))
        assertEquals("请求超时，请稍后重试", MiniMaxErrorParser.parse(1001, ""))
        assertEquals("触发限流，请稍后重试", MiniMaxErrorParser.parse(1002, ""))
    }

    @Test
    fun `minimax includes status msg for parameter errors`() {
        assertEquals("输入参数错误: bad voice", MiniMaxErrorParser.parse(2013, "bad voice"))
    }

    @Test
    fun `minimax unknown code falls back to generic message`() {
        assertEquals("语音合成失败: oops (code: 9999)", MiniMaxErrorParser.parse(9999, "oops"))
    }

    // ---- Tencent ----

    @Test
    fun `tencent null code uses original message`() {
        assertEquals("语音合成失败: 未知错误", TencentErrorParser.friendlyErrorMessage(null, null))
        assertEquals("语音合成失败: net down", TencentErrorParser.friendlyErrorMessage(null, "net down"))
    }

    @Test
    fun `tencent maps known error codes`() {
        assertEquals(
            "语音合成失败: 连接服务器失败 (错误码: -409)",
            TencentErrorParser.friendlyErrorMessage(-409, "raw")
        )
        assertEquals(
            "语音合成失败: 资源包配额已用尽，请检查您的资源包 (错误码: 3022)",
            TencentErrorParser.friendlyErrorMessage(3022, "raw")
        )
    }

    @Test
    fun `tencent maps streaming server error codes`() {
        assertEquals(
            "语音合成失败: 认证失败，请检查 App ID、Secret ID 与 Secret Key (错误码: 10003)",
            TencentErrorParser.friendlyErrorMessage(10003, "raw")
        )
        assertEquals(
            "语音合成失败: 输入文本超过最大长度限制 (错误码: 10007)",
            TencentErrorParser.friendlyErrorMessage(10007, "raw")
        )
        assertEquals(
            "语音合成失败: 账号当前调用并发超限，请稍后重试 (错误码: 10002)",
            TencentErrorParser.friendlyErrorMessage(10002, "raw")
        )
        assertEquals(
            "语音合成失败: 语音合成引擎超时，请稍后重试 (错误码: 20003)",
            TencentErrorParser.friendlyErrorMessage(20003, "raw")
        )
    }

    @Test
    fun `tencent unknown code passes through original message`() {
        assertEquals(
            "语音合成失败: boom (错误码: 12345)",
            TencentErrorParser.friendlyErrorMessage(12345, "boom")
        )
    }

    // ---- OpenAI ----

    @Test
    fun `openai combines message with hint for known code`() {
        val body = """
            {"error":{"message":"Incorrect API key provided","type":"invalid_request_error","code":"invalid_api_key"}}
        """.trimIndent()
        assertEquals(
            "Incorrect API key provided（认证失败：请检查 API Key 是否正确）",
            OpenAIErrorParser.parse(body)
        )
    }

    @Test
    fun `openai maps quota and model errors`() {
        val quota = """{"error":{"message":"quota exceeded","code":"insufficient_quota"}}"""
        assertEquals("quota exceeded（配额已用尽或余额不足，请检查账户额度）", OpenAIErrorParser.parse(quota))

        val model = """{"error":{"message":"no such model","code":"model_not_found"}}"""
        assertEquals("no such model（接口或模型不存在：请检查 API 地址与模型 ID）", OpenAIErrorParser.parse(model))
    }

    @Test
    fun `openai maps error types without code`() {
        val invalidRequest = """{"error":{"message":"bad voice","type":"invalid_request_error"}}"""
        assertEquals("bad voice（请求参数错误：请检查模型 ID、音色 ID 或文本内容）", OpenAIErrorParser.parse(invalidRequest))

        val serverError = """{"error":{"type":"server_error","message":"boom"}}"""
        assertEquals("boom（服务暂时不可用，请稍后重试）", OpenAIErrorParser.parse(serverError))
    }

    @Test
    fun `openai message passes through without hint`() {
        val body = """{"error":{"message":"custom upstream failure"}}"""
        assertEquals("custom upstream failure", OpenAIErrorParser.parse(body))
    }

    @Test
    fun `openai tolerates degraded gateway shapes`() {
        assertEquals("plain error", OpenAIErrorParser.parse("""{"error":"plain error"}"""))
        assertEquals("root message", OpenAIErrorParser.parse("""{"message":"root message"}"""))
    }

    @Test
    fun `openai falls back to generic message`() {
        assertEquals("语音合成失败", OpenAIErrorParser.parse("not-a-json"))
        assertEquals("语音合成失败", OpenAIErrorParser.parse("""{"foo":1}"""))
        // 无 message 时仍透出 code 对应的中文指引
        assertEquals(
            "语音合成失败：认证失败：请检查 API Key 是否正确",
            OpenAIErrorParser.parse("""{"error":{"code":"invalid_api_key"}}""")
        )
    }

    // ---- 阿里云百炼 / Qwen-Audio-TTS ----

    @Test
    fun `aliyun task failed parses header error code hint`() {
        val body = """{"header":{"error_code":"InvalidParameter","error_message":"[tts:]Engine return error code: 418"},"payload":{}}"""
        assertEquals(
            "请求参数错误：请检查模型、音色与文本内容",
            AliyunErrorParser.fromTaskFailure(240080, "raw", body)
        )
        val auth = """{"header":{"error_code":"InvalidApiKey","error_message":"Invalid API-key provided."}}"""
        assertEquals("认证失败，请检查 API Key 配置", AliyunErrorParser.fromTaskFailure(240080, null, auth))
        val rate = """{"header":{"error_code":"Throttling","error_message":"Requests rate limit exceeded"}}"""
        assertEquals("请求过于频繁，请稍后重试", AliyunErrorParser.fromTaskFailure(240080, null, rate))
    }

    @Test
    fun `aliyun task failed falls back to sdk code when response unavailable`() {
        assertEquals(
            "语音合成超时，请检查网络连接",
            AliyunErrorParser.fromTaskFailure(144503, null, "not-json")
        )
        assertEquals(
            "网络连接失败，请检查网络连接",
            AliyunErrorParser.fromTaskFailure(144505, null, null)
        )
        assertEquals(
            "语音合成失败: boom (code: UnknownX)",
            AliyunErrorParser.fromTaskFailure(
                240080,
                "boom",
                """{"header":{"error_code":"UnknownX","error_message":"boom"}}"""
            )
        )
    }

    @Test
    fun `aliyun local sdk code mapping`() {
        assertEquals("认证失败，请检查 API Key 配置", AliyunErrorParser.friendlyMessage(144203))
        assertEquals("认证失败，请检查 API Key 配置", AliyunErrorParser.friendlyMessage(140008))
        assertEquals("网络连接超时，请检查网络设置", AliyunErrorParser.friendlyMessage(144502))
        assertEquals("语音合成超时，请检查网络连接", AliyunErrorParser.friendlyMessage(144503))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(144501))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(144505))
        assertEquals("接口地址无效，请检查 API 地址", AliyunErrorParser.friendlyMessage(141011))
        assertEquals(
            "请求参数错误：请检查模型、音色与文本内容",
            AliyunErrorParser.friendlyMessage(144504)
        )
        assertEquals("语音合成引擎初始化失败", AliyunErrorParser.friendlyMessage(999999))
        assertEquals("服务器错误，请稍后重试", AliyunErrorParser.friendlyMessage(240080))
        assertEquals("语音合成失败: detail (错误码: 123456)", AliyunErrorParser.friendlyMessage(123456, "detail"))
        assertEquals("语音合成失败: 未知错误 (错误码: 123456)", AliyunErrorParser.friendlyMessage(123456))
    }

    @Test
    fun `aliyun documented tts return codes map to friendly messages`() {
        assertEquals("认证失败，请检查 API Key 配置", AliyunErrorParser.friendlyMessage(144001))
        assertEquals("认证失败，请检查 API Key 配置", AliyunErrorParser.friendlyMessage(144003))
        assertEquals("接口地址无效，请检查 API 地址", AliyunErrorParser.friendlyMessage(141011))
        assertEquals("网络连接超时，请检查网络设置", AliyunErrorParser.friendlyMessage(144502))
        assertEquals("语音合成超时，请检查网络连接", AliyunErrorParser.friendlyMessage(140017))
        assertEquals("语音合成超时，请检查网络连接", AliyunErrorParser.friendlyMessage(144004))
        assertEquals("语音合成超时，请检查网络连接", AliyunErrorParser.friendlyMessage(144503))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(141007))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(141008))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(141010))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(144008))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(144103))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(10000012))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(10000015))
        assertEquals("网络连接失败，请检查网络连接", AliyunErrorParser.friendlyMessage(10000018))
        assertEquals("请求参数错误：请检查模型、音色与文本内容", AliyunErrorParser.friendlyMessage(140002))
        assertEquals("请求参数错误：请检查模型、音色与文本内容", AliyunErrorParser.friendlyMessage(140100))
        assertEquals("请求参数错误：请检查模型、音色与文本内容", AliyunErrorParser.friendlyMessage(140101))
        assertEquals("请求参数错误：请检查模型、音色与文本内容", AliyunErrorParser.friendlyMessage(141013))
        assertEquals("请求参数错误：请检查模型、音色与文本内容", AliyunErrorParser.friendlyMessage(144300))
        assertEquals("语音合成状态错误，请重试", AliyunErrorParser.friendlyMessage(140013))
        assertEquals("语音合成状态错误，请重试", AliyunErrorParser.friendlyMessage(144500))
        assertEquals("当前语音合成引擎不支持该协议，请升级应用", AliyunErrorParser.friendlyMessage(140019))
        assertEquals("请求过于频繁或并发超限，请稍后重试", AliyunErrorParser.friendlyMessage(144005))
        assertEquals("语音合成请求创建失败，请重试", AliyunErrorParser.friendlyMessage(144507))
        assertEquals("语音合成任务失败", AliyunErrorParser.friendlyMessage(141002))
    }

    @Test
    fun `aliyun server error code prefix hints`() {
        val throttling = """{"header":{"error_code":"Throttling.AllocationQuota","error_message":"quota"}}"""
        assertEquals("请求过于频繁，请稍后重试", AliyunErrorParser.fromTaskFailure(240080, null, throttling))
        val param = """{"header":{"error_code":"InvalidParameter.DataInspection","error_message":"bad"}}"""
        assertEquals("请求参数错误：请检查模型、音色与文本内容", AliyunErrorParser.fromTaskFailure(240080, null, param))
        val arrearage = """{"header":{"error_code":"Arrearage","error_message":"overdue"}}"""
        assertEquals("账户余额不足或配额已用尽，请检查账户额度", AliyunErrorParser.fromTaskFailure(240080, null, arrearage))
    }
}
