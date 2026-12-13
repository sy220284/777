# Android 代理/VPN 下的模型流式连接排查

## 先区分网络与模型路由

核对同一请求的模型、协议、连接状态与失败阶段。记录 Android 网络切换、代理重连或应用退到后台的时间，不收集密钥、完整请求体或私人网络配置。检查系统给应用和 VPN 的后台权限；优先在稳定网络上对比，避免在收费任务中途切换网络。

旧版星辰 VPN 1.0.15 的分流菜单和保活设置只适用于当时的排查个案。代理保活间隔不是模型读取超时，也不能保证 SSE 续传。

## 777 运行与恢复规则

- 常规 [Chat Completions](../app/src/main/java/com/labteto/dshmobile/local/DeepSeekClient.kt) 读取空闲上限是 180 秒，[Anthropic Messages](../app/src/main/java/com/labteto/dshmobile/local/model/AnthropicMessagesClient.kt) 和 [Responses](../app/src/main/java/com/labteto/dshmobile/local/model/OpenAiResponsesClient.kt) 通常为 300 秒。官方 DeepSeek 的 Chat Completions 与非套餐 Responses 请求单独使用 12 分钟读取窗口。读取空闲时间不是整轮总时长，取消和进展检查仍独立生效。
- 已被模型服务接收的请求禁止自动重放整轮推理，保留既有安全续接和已执行工具去重的边界。
- 底层 OkHttp 对默认可重传的 POST 请求体可能自动恢复并再次发送；777 的模型推理请求体现在明确标记为 **isOneShot**，由上层统一执行安全重试，避免代理断线时绕过受理状态门禁。
- 新增的 `transport_kind` 单独记录底层异常：`timeout`、`dns_failure`、`tls_failure`、`connection_reset`、`broken_pipe`、`unexpected_eof`、`stream_incomplete` 等；不会覆盖 `failure_kind=stream_interrupted`。
- 前台请求失败日志补充 `network_path_at_start` 与 `network_path_at_failure`，只包含 VPN/Wi-Fi/蜂窝与 Android 网络是否已验证，不记录 IP、SSID、代理节点或凭证。
- 对照 `request_uid` 和 `request_id` 把 777 失败日志与同一时刻代理连接日志关联，才能确认是网络切换、节点掉线、上游超时，还是 SSE 终止标记丢失。

## 必须验证

用可控、无副作用的请求，在相同模型和协议下对照稳定网络、Wi-Fi 与蜂窝切换、VPN 重连和前后台切换。记录实际设备、系统版本、出错阶段与恢复结果；不得把日志字段齐全当成真机恢复已验证。
