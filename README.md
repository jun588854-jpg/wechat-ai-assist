# 聊天军师 · 增强开源版

选择聊天截图，核对最后一句是谁说的，再给出简短分析和可复制的回复建议。**使用你自己的火山方舟 API Key 和支持图片理解的模型，无需激活码。**

**[下载 Android 开源版 v1.4.20-open](https://github.com/jun588854-jpg/wechat-ai-assist/releases/download/v1.4.20-open/WechatAIAssist-open-v1.4.20.apk)** · [版本说明](https://github.com/jun588854-jpg/wechat-ai-assist/releases/tag/v1.4.20-open)

<img src="docs/images/overview-v1.4.20.png" alt="聊天军师功能介绍：聊天分析、三种回复建议、悬浮助手与回复偏好" width="540">

上图为虚构聊天示例，实际界面见下方开源版截图。

## 首次使用

1. 安装 APK（Android 8.0 或更高版本）。开源版是独立应用，不会覆盖原版，也不会读取原版的账号、订阅或设置。
2. 在[火山方舟控制台](https://console.volcengine.com/ark)准备 API Key，以及支持图片输入与 Chat Completions 的视觉模型 ID 或接入点 ID。接入点需处于可用状态。
3. 打开 **设置 → 火山方舟**，填入这两项。可先点「测试连接」，再点「保存配置」。测试只发一条简短的文本请求，不保存配置，也不验证读图能力。
4. 允许悬浮窗权限，再从首页点「选择聊天截图」。首次分析前请阅读上传提示。建议先用虚构对话试一下，确保模型支持图片。
5. 点按建议复制，长按收藏。「换一批」会重新分析；也可以加截图或补充一句要求。应用不会自动发消息。

## 界面实拍

<table>
  <tr>
    <th>截图分析首页</th>
    <th>火山方舟设置</th>
  </tr>
  <tr>
    <td><img src="docs/images/android-home.png" alt="首页：配置火山方舟、选择聊天截图和回复偏好" width="280"></td>
    <td><img src="docs/images/android-ark-settings.png" alt="设置：输入 API Key 和视觉模型或接入点 ID，测试连接和保存" width="280"></td>
  </tr>
</table>

## 回复与偏好

- **截图分析**：结合底部局部图核对发送者和最近消息，区分已发送内容与输入框草稿。每轮最多 5 张截图。
- **回复方向**：默认「自然接话」「轻松幽默」「主动推进」。可在「回复偏好」里另开「感受表达」，默认关闭。
- **个性化**：可选说话风格、关系阶段和聊天对象。支持简洁浅色、幻彩玻璃、柔彩 2.5D 三种风格，面板高度、字号和反馈入口可调。

## 数据与费用

- 开源版没有内置 API Key、默认接入点或开发者中转服务。密钥和模型配置使用 Android Keystore 管理的密钥加密保存在本机。修改模型时，密钥留空可沿用已保存的值。「清除配置」会移除配置并停止悬浮助手。
- API 请求通过 HTTPS 直连火山方舟北京区域的 [Chat API](https://docs.volcengine.com/docs/ark/chat-api?lang=zh)。上传内容包括本轮所选截图及局部图、识别出的对话、已设置的回复偏好和语气样本等。请先遮挡隐私信息，不要在 Issue 中粘贴密钥或真实聊天记录。
- 截图只用于本轮内存中的分析；停止悬浮助手会清空本轮截图。手动收藏的回复、偏好和反馈保存在本机，可自行管理。云端数据处理以服务商政策为准。
- 测试连接、分析与重新生成均可能产生方舟费用，由所填密钥所属账号承担。完整分析分读图和生成两次请求。AI 可能误读截图，请自行核对。

## 从源码构建

使用 Android Studio、JDK 21、Android SDK 36.1，打开仓库根目录。构建不需要 API Key，不要把密钥写入源码或提交到 GitHub。

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Windows 使用 `gradlew.bat`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。要在干净的模拟器运行设备测试，执行 `./gradlew :app:connectedDebugAndroidTest`；测试使用模拟响应，无需真实 Key。自行编译的安装包与发布包签名不同，建议在独立模拟器中测试。

开源版包名为 `com.aiassist.wechat.community`。仓库中原有的 `server/` 与部署文档为旧版历史资料，本版无需部署或连接这些服务。[旧版发布说明](https://github.com/jun588854-jpg/wechat-ai-assist/releases/tag/v1.4.20)仅供查阅。
