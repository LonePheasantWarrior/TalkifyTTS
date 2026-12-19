package com.github.lonepheasantwarrior.talkify.service.provider

import com.github.lonepheasantwarrior.talkify.service.TtsErrorCode
import org.json.JSONObject

/**
 * 各供应商 API 错误响应到用户可读中文消息的映射。
 *
 * 纯函数实现，便于单元测试。
 */
internal object VolcengineErrorParser {

    /**
     * 解析火山引擎 3.0 错误响应体 / 流内 error 事件。
     *
     * 顶层 `event=error`，错误字段位于同级 `error` 对象：
     * `{"event":"error","error":{"type":"...","code":"...","message":"...","param":...,"request_id":"..."}}`。
     * 优先透出服务端 message；无 message 时按错误码/类型映射为友好中文提示。
     */
    fun parse(errorBody: String): String {
        return try {
            val json = JSONObject(errorBody)
            val errorObject = json.optJSONObject("error")
                ?: return TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED)
            val message = (errorObject.opt("message") as? String).orEmpty()
            if (message.contains("requested resource not granted", ignoreCase = true)) {
                return "火山引擎资源未授权：请检查当前 API Key 是否已开通豆包语音合成 3.0"
            }
            if (message.isNotBlank()) return message

            val code = errorObject.optString("code", "")
            val type = errorObject.optString("type", "")
            val hint = hintFor(code, type)
            when {
                hint.isNotBlank() && code.isNotBlank() -> "$hint (code: $code)"
                hint.isNotBlank() -> hint
                code.isNotBlank() -> "语音合成失败 (code: $code)"
                else -> TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED)
            }
        } catch (_: Exception) {
            TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED)
        }
    }

    /** 3.0 错误码/错误类型 → 中文指引（无法识别时返回空串） */
    private fun hintFor(code: String, type: String): String = when (code) {
        "invalid_api_key", "missing_api_key", "invalid_authorization_header", "unauthorized" ->
            "认证失败：请检查 API Key 是否正确"
        "insufficient_credits" -> "余额不足：请充值后再试"
        "forbidden", "insufficient_permissions", "voice_access_denied", "model_access_denied" ->
            "无权访问：请确认账号已开通对应服务或音色权限"
        "invalid_voice_id" -> "音色 ID 无效：请选择 3.0 版本音色"
        "voice_not_found" -> "音色不存在：请检查所选音色"
        "invalid_voice_settings" -> "音色参数无效：请检查语速、音量或音调设置"
        "unsupported_model" -> "当前接口不支持该模型：请检查模型 ID"
        "model_not_found" -> "模型不存在：请检查模型 ID"
        "pronunciation_dictionary_not_found" -> "发音词典不存在：请检查发音词典配置"
        "rate_limit_exceeded", "concurrent_limit_exceeded" -> "请求过于频繁，请稍后重试"
        "internal_error" -> "服务暂时不可用，请稍后重试"
        "text_too_long" -> "文本过长，请缩短后重试"
        "empty_text", "invalid_text", "invalid_parameters", "missing_required_field",
        "invalid_output_format", "bad_request", "malformed_json", "invalid_content_type",
        "request_too_large" -> "请求参数错误，请检查配置与文本内容"
        else -> when (type) {
            "authentication_error" -> "认证失败：请检查 API Key 是否正确"
            "payment_required" -> "余额不足：请充值后再试"
            "authorization_error" -> "无权访问：请确认账号已开通对应服务或音色权限"
            "not_found" -> "资源不存在：请检查音色与模型 ID"
            "rate_limit_error" -> "请求过于频繁，请稍后重试"
            "validation_error", "invalid_request" -> "请求参数错误，请检查配置与文本内容"
            "internal_error" -> "服务暂时不可用，请稍后重试"
            else -> ""
        }
    }
}

internal object MiniMaxErrorParser {

    /**
     * 解析 MiniMax API 错误码为中文错误消息
     *
     * 对应 MiniMax WebSocket API 的 base_resp.status_code 错误码表
     */
    fun parse(statusCode: Int, statusMsg: String): String {
        return when (statusCode) {
            1000 -> "未知错误: $statusMsg"
            1001 -> "请求超时，请稍后重试"
            1002 -> "触发限流，请稍后重试"
            1004 -> "鉴权失败，请检查 API Key"
            1039 -> "触发 TPM 限流，请稍后重试"
            1042 -> "非法字符超过 10%，请检查文本内容"
            2013 -> "输入参数错误: $statusMsg"
            2201 -> "超时断开连接"
            2202 -> "非法事件: $statusMsg"
            2203 -> "空文本，已跳过"
            2204 -> "超出字符限制，已跳过"
            2205 -> "请求超限"
            else -> "语音合成失败: $statusMsg (code: $statusCode)"
        }
    }
}

internal object GoogleErrorParser {

    /**
     * 解析 Gemini API 错误响应体
     *
     * 标准结构：`{"error": {"code": 429, "message": "...", "status": "RESOURCE_EXHAUSTED"}}`。
     * 优先透出服务端 message，并按 status/code 附加中文指引。
     */
    fun parse(errorBody: String): String {
        return try {
            val json = JSONObject(errorBody)
            val error = json.optJSONObject("error")
                ?: return TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED)

            val serverMessage = error.optString("message", "")
            val status = error.optString("status", "")
            val code = error.optInt("code", 0)
            val hint = when {
                status == "UNAUTHENTICATED" || code == 401 -> "认证失败：请检查 API Key 是否正确"
                status == "PERMISSION_DENIED" || code == 403 -> "访问被拒绝：请确认 API Key 已开通 Gemini TTS 权限"
                status == "NOT_FOUND" || code == 404 -> "接口或模型不存在：请检查 API 地址与模型 ID"
                status == "RESOURCE_EXHAUSTED" || code == 429 -> "配额已用尽或请求过于频繁，请稍后重试"
                status == "FAILED_PRECONDITION" -> "前置条件不满足：请确认已在 Google AI Studio 开通相应服务"
                status == "INVALID_ARGUMENT" || code == 400 -> "请求参数错误：请检查模型 ID、音色 ID 或文本内容"
                status == "UNAVAILABLE" || status == "INTERNAL" -> "Google 服务暂时不可用，请稍后重试"
                else -> ""
            }
            when {
                serverMessage.isNotBlank() && hint.isNotBlank() -> "$serverMessage（$hint）"
                serverMessage.isNotBlank() -> serverMessage
                hint.isNotBlank() -> "语音合成失败：$hint"
                else -> "语音合成失败 (code: $code)"
            }
        } catch (_: Exception) {
            TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED)
        }
    }
}

internal object OpenAIErrorParser {

    /**
     * 解析 OpenAI /v1/audio/speech 错误响应体
     *
     * 标准结构：`{"error": {"message": "...", "type": "invalid_request_error", "code": "invalid_api_key"}}`。
     * 第三方转接平台形态可能退化为 `{"error": "..."}` 或 `{"message": "..."}`，均做兼容。
     */
    fun parse(errorBody: String): String {
        return try {
            val json = JSONObject(errorBody)

            val error = json.opt("error")
            // 兼容退化形态：error 为纯字符串
            if (error is String) {
                return error.ifBlank { TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED) }
            }

            val errorObject = error as? JSONObject
                // 兼容退化形态：错误信息直接在根节点 message 字段
                ?: return json.optString("message", "")
                    .ifBlank { TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED) }

            val serverMessage = errorObject.optString("message", "")
            val type = errorObject.optString("type", "")
            val code = errorObject.optString("code", "")
            val hint = when {
                code == "invalid_api_key" -> "认证失败：请检查 API Key 是否正确"
                code == "insufficient_quota" -> "配额已用尽或余额不足，请检查账户额度"
                code == "model_not_found" -> "接口或模型不存在：请检查 API 地址与模型 ID"
                code == "rate_limit_exceeded" -> "请求过于频繁，请稍后重试"
                type == "invalid_request_error" -> "请求参数错误：请检查模型 ID、音色 ID 或文本内容"
                type == "server_error" -> "服务暂时不可用，请稍后重试"
                else -> ""
            }
            when {
                serverMessage.isNotBlank() && hint.isNotBlank() -> "$serverMessage（$hint）"
                serverMessage.isNotBlank() -> serverMessage
                hint.isNotBlank() -> "语音合成失败：$hint"
                else -> "语音合成失败"
            }
        } catch (_: Exception) {
            TtsErrorCode.getErrorMessage(TtsErrorCode.ERROR_SYNTHESIS_FAILED)
        }
    }
}

internal object TencentErrorParser {

    private val ERROR_CODE_MAP = mapOf(
        // SDK 客户端本地错误码（-400 ~ -410）
        -400 to "客户端参数不能为空",
        -401 to "认证信息不能为空",
        -402 to "请求参数不能为空",
        -403 to "监听器不能为空",
        -404 to "应用ID不能为空",
        -405 to "密钥ID不能为空",
        -406 to "密钥Key不能为空",
        -407 to "启动合成器失败",
        -408 to "发送文本失败",
        -409 to "连接服务器失败",
        -410 to "状态错误",
        // 流式语音合成服务端错误码（10001 ~ 10009 / 20000 ~ 20003）
        10001 to "参数不合法，请检查音色与合成参数",
        10002 to "账号当前调用并发超限，请稍后重试",
        10003 to "认证失败，请检查 App ID、Secret ID 与 Secret Key",
        10004 to "客户端数据上传超时",
        10005 to "客户端连接已断开",
        10006 to "输入文本包含不支持的 SSML 标记",
        10007 to "输入文本超过最大长度限制",
        10008 to "输入文本通道已关闭",
        10009 to "输入文本超时未发送",
        20000 to "服务端处理错误，请稍后重试",
        20001 to "服务端服务处理失败，请稍后重试",
        20002 to "语音合成引擎处理失败，请稍后重试",
        20003 to "语音合成引擎超时，请稍后重试",
        3022 to "资源包配额已用尽，请检查您的资源包"
    )

    /** 将腾讯云 SDK 错误码映射为用户可读的中文错误消息 */
    fun friendlyErrorMessage(code: Int?, originalMessage: String?): String {
        val codeValue = code ?: return "语音合成失败: ${originalMessage ?: "未知错误"}"

        val mappedMessage = ERROR_CODE_MAP[codeValue]
        return if (mappedMessage != null) {
            "语音合成失败: $mappedMessage (错误码: $codeValue)"
        } else {
            val message = originalMessage ?: "未知错误"
            "语音合成失败: $message (错误码: $codeValue)"
        }
    }
}

internal object AliyunErrorParser {

    // 百炼 NUI SDK 流式语音合成（MODE_STREAM_INPUT_TTS）接口返回码
    private const val CODE_ENGINE_INVALID = 140001
    private const val CODE_TEXT_EMPTY = 140002
    private const val CODE_AUTH_FAILED = 140008
    private const val CODE_OPERATE_INVALID = 140011
    private const val CODE_STATE_INVALID = 140013
    private const val CODE_WAIT_TIMEOUT = 140017
    private const val CODE_PROTOCOL_UNSUPPORTED = 140019
    private const val CODE_PARAM_ILLEGAL = 140100
    private const val CODE_PARAM_VALUE_ILLEGAL = 140101
    private const val CODE_CLOUD_TASK_FAILED = 141002
    private const val CODE_NETWORK_INTERRUPTED = 141007
    private const val CODE_SSL_FAILED = 141008
    private const val CODE_DNS_FAILED = 141010
    private const val CODE_INVALID_URL = 141011
    private const val CODE_PARAM_ERROR = 141013
    private const val CODE_CLOUD_AUTH_FAILED = 144001
    private const val CODE_CLOUD_INVALID_MESSAGE = 144002
    private const val CODE_CLOUD_INVALID_TOKEN = 144003
    private const val CODE_CLOUD_WAIT_TIMEOUT = 144004
    private const val CODE_CLOUD_CONCURRENCY_LIMIT = 144005
    private const val CODE_CLOUD_DEFAULT_ERROR = 144006
    private const val CODE_STREAM_INCOMPLETE = 144008
    private const val CODE_CLIENT_DISCONNECT = 144103
    private const val CODE_MISSING_API_KEY = 144203
    private const val CODE_CLOUD_INVALID_PARAM = 144300
    private const val CODE_STATE_NOT_ALLOWED = 144500
    private const val CODE_SEND_FAILED = 144501
    private const val CODE_START_TIMEOUT = 144502
    private const val CODE_STOP_TIMEOUT = 144503
    private const val CODE_INVALID_PARAM = 144504
    private const val CODE_NOT_CONNECTED = 144505
    private const val CODE_REQUEST_CREATE_FAILED = 144507
    private const val CODE_UNKNOWN = 999999

    /** TASK_FAILED 回调中的服务端错误码（header.error_code + error_message） */
    private const val CODE_SERVER_ERROR_MESSAGE = 240080

    /** 事件回调中 SDK 本地网络/SSL/TLS 错误码（10000012..10000018） */
    private val LOCAL_NETWORK_ERROR_CODES = 10000012..10000018

    /** 旧版 NUI 底层网络错误码（SSL/DNS/连接/HTTP 收发等，作为事件兜底兼容） */
    private val LEGACY_NETWORK_ERROR_CODES = setOf(
        240063, 240064, 240065, 240066, 240067, 240068, 240072, 240073,
    )

    /**
     * TASK_FAILED 事件错误解析：优先解析 all_response.header 的 error_code / error_message，
     * 服务端错误按错误码映射为中文指引；本地/未知错误回落到 SDK 错误码映射。
     */
    fun fromTaskFailure(retCode: Int, errorMessage: String?, allResponse: String?): String {
        var errorCode = ""
        var serverMessage = errorMessage.orEmpty()
        if (!allResponse.isNullOrBlank()) {
            try {
                val header = JSONObject(allResponse).optJSONObject("header")
                if (header != null) {
                    errorCode = header.optString("error_code", "")
                    val message = header.optString("error_message", "")
                    if (message.isNotBlank()) serverMessage = message
                }
            } catch (_: Exception) {
                // 非 JSON / 字段异常：继续按 retCode 与原始 error_message 兜底
            }
        }
        val codeHint = hintForServerCode(errorCode)
        if (codeHint.isNotBlank()) return codeHint
        if (errorCode.isNotBlank()) {
            return if (serverMessage.isNotBlank()) {
                "语音合成失败: $serverMessage (code: $errorCode)"
            } else {
                "语音合成失败 (code: $errorCode)"
            }
        }
        return friendlyMessage(retCode, serverMessage.ifBlank { null })
    }

    /** 将 NUI SDK 本地错误码 / 百炼协议事件码映射为用户可读中文错误消息 */
    fun friendlyMessage(code: Int, detail: String? = null): String {
        val mapped = when (code) {
            CODE_MISSING_API_KEY, CODE_AUTH_FAILED, CODE_CLOUD_AUTH_FAILED,
            CODE_CLOUD_INVALID_TOKEN ->
                "认证失败，请检查 API Key 配置"

            CODE_INVALID_URL ->
                "接口地址无效，请检查 API 地址"

            CODE_START_TIMEOUT, 240091 ->
                "网络连接超时，请检查网络设置"

            CODE_WAIT_TIMEOUT, CODE_STOP_TIMEOUT, CODE_CLOUD_WAIT_TIMEOUT ->
                "语音合成超时，请检查网络连接"

            CODE_SEND_FAILED, CODE_NOT_CONNECTED, CODE_NETWORK_INTERRUPTED,
            CODE_SSL_FAILED, CODE_DNS_FAILED, CODE_STREAM_INCOMPLETE,
            CODE_CLIENT_DISCONNECT ->
                "网络连接失败，请检查网络连接"

            CODE_PARAM_ILLEGAL, CODE_PARAM_VALUE_ILLEGAL, CODE_PARAM_ERROR,
            CODE_INVALID_PARAM, CODE_TEXT_EMPTY, CODE_CLOUD_INVALID_MESSAGE,
            CODE_CLOUD_INVALID_PARAM ->
                "请求参数错误：请检查模型、音色与文本内容"

            CODE_OPERATE_INVALID, CODE_STATE_INVALID, CODE_STATE_NOT_ALLOWED ->
                "语音合成状态错误，请重试"

            CODE_PROTOCOL_UNSUPPORTED ->
                "当前语音合成引擎不支持该协议，请升级应用"

            CODE_CLOUD_CONCURRENCY_LIMIT ->
                "请求过于频繁或并发超限，请稍后重试"

            CODE_CLOUD_TASK_FAILED -> "语音合成任务失败"

            CODE_REQUEST_CREATE_FAILED -> "语音合成请求创建失败，请重试"

            CODE_CLOUD_DEFAULT_ERROR, CODE_SERVER_ERROR_MESSAGE, 240074, 240075 ->
                "服务器错误，请稍后重试"

            CODE_ENGINE_INVALID, CODE_UNKNOWN ->
                "语音合成引擎初始化失败"

            else -> when {
                code in LOCAL_NETWORK_ERROR_CODES || code in LEGACY_NETWORK_ERROR_CODES ->
                    "网络连接失败，请检查网络连接"

                else -> null
            }
        }
        if (mapped != null) return mapped
        val message = detail?.takeIf { it.isNotBlank() } ?: "未知错误"
        return "语音合成失败: $message (错误码: $code)"
    }

    /** 百炼服务端 header.error_code → 中文指引；支持带子类型后缀的错误码前缀匹配 */
    private fun hintForServerCode(errorCode: String): String {
        val code = errorCode.trim().lowercase()
        if (code.isEmpty()) return ""
        return when {
            code in AUTH_ERROR_CODES || code.startsWith("invalidapikey") ||
                code.startsWith("invalidaccesskeyid") || code.startsWith("invalidtoken") ->
                "认证失败，请检查 API Key 配置"

            code.startsWith("throttling") || code in RATE_LIMIT_ERROR_CODES ->
                "请求过于频繁，请稍后重试"

            code.startsWith("allocationquota") || code.startsWith("arrearage") ||
                code in QUOTA_ERROR_CODES ->
                "账户余额不足或配额已用尽，请检查账户额度"

            code.startsWith("invalidparameter") || code in PARAM_ERROR_CODES ->
                "请求参数错误：请检查模型、音色与文本内容"

            code.startsWith("modelnotfound") || code == "model.notfound" ||
                code == "notfound" ->
                "模型不存在，请检查模型 ID"

            code.startsWith("internalerror") || code == "serviceunavailable" ||
                code == "internal_error" ->
                "服务器错误，请稍后重试"

            else -> ""
        }
    }

    private val AUTH_ERROR_CODES = setOf(
        "invalid_api_key", "invalid_access_key_id", "unauthorized", "invalid_token",
    )

    private val RATE_LIMIT_ERROR_CODES = setOf(
        "ratelimit", "rate_limit", "limitexceeded", "throttling.rate",
    )

    private val QUOTA_ERROR_CODES = setOf(
        "insufficientbalance", "quotaexceeded", "insufficient_quota",
    )

    private val PARAM_ERROR_CODES = setOf(
        "invalid_parameter", "badrequest", "invalidrequest",
    )
}
