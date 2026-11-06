---
title: 语音条与音色克隆：从 TTS 到 silk 的整条链路
slug: voice-tts-silk
date: 2026-11-05
tags: [开源, Java, AI, QQ机器人]
summary: TTS → silk 的整条链路
---

# 语音条与音色克隆：从 TTS 到 silk 的整条链路

> 暖屿 Warm Isle · 会记事、会主动找你的 QQ AI 陪聊机器人 · Gitee `menran/warm_isle` · QQ 群 **601921002**
> 系列第 12 篇。项目：暖屿 Warm Isle。代码：`voice/` 包（13 个类）。

## 一、一条语音要经过几步

```
文字 → TTS（MiMo）→ 音频文件（wav/mp3）
     → ffmpeg 转码（采样率/单声道）
     → OneBot 发送（NapCat 负责封装成 silk）
     → 对方 QQ 里是一条语音条
```

反方向（对方发语音）：

```
silk → NapCat 解码成音频 → 下载 → ASR（MiMo）→ 文本进上下文
```

两个方向都不是"调一个接口"那么简单，真正麻烦的是**格式**和**什么时候该发**。

## 二、silk 这件事交给协议端

QQ 的语音格式是 silk（Silk 编码）。自己编不是不行（有开源的 silk 编解码），但没必要——NapCat 收到音频文件会自己转。

所以业务层只负责：**生成一个能被协议端接受的音频文件**，剩下的不管。

这也是"协议端解耦"的好处：换 SnowLuma 时，语音发送逻辑没改。

## 三、音色克隆：五步，缺一不可

`VoiceCloneService` 的注释就是流程：

> 上传样本 → ffmpeg 转 24k 单声道 WAV → 质检（时长/音量/静音/ASR 人声校验）
> → 入库成可命名的音色 → 合成时把该样本作为 DataURL 传给 MiMo 的 voiceclone 模型。

```java
private static final long MAX_BYTES = 10L * 1024 * 1024;
```

**质检**是最容易被忽略的一步。不做质检，用户传一段 2 秒的杂音，克隆出来的声音就成了"电音怪物"，而且他会以为是产品坏了。

质检项：

| 项 | 判断 | 不合格时 |
|---|---|---|
| 时长 | 太短（< 5s）学不出音色 | 拒绝并提示 |
| 音量 | 平均音量过低 | 提示重录 |
| 静音比例 | 大段静音 | 提示重录 |
| 人声校验 | ASR 转出来是不是正常句子 | 拒绝（可能是音乐/噪音） |

`AudioAnalyzer` 用 ffmpeg 的 `volumedetect` / `silencedetect` 输出来判断，不引入额外库：

```java
private static final Pattern MEAN_DB = Pattern.compile("mean_volume:\\s*(-?\\d+(?:\\.\\d+)?) dB");
private static final Pattern SILENCE = Pattern.compile("silence_duration:\\s*(\\d+(?:\\.\\d+)?)");
```

## 四、TTS 失败也要能聊天

`VoiceService` 的处理原则：**语音是增强，不是依赖**。

- TTS 超时/报错 → 自动退回文字；
- 音频文件生成失败 → 退文字；
- 协议端发送失败 → 记录日志，不重试（避免重复语音）。

## 五、什么时候发语音：概率 + 频控 + 场景

`ChatVoiceReplier` 的规则：

> 你明确要语音时一定发；夜间按可配置概率发；其余发文字。
> 频控：两次语音至少 90 分钟，每天最多 3 条；对方明确要语音时跳过间隔限制。

```java
private static final int EXPLICIT_DAILY_CAP = 6;   // 明确要求时的每日上限
```

概率不是常数，会按场景乘系数：

```java
if (explicitRequest) probability = Math.min(1, probability * 1.8);
if (markedVoice)    probability = Math.min(1, probability * 1.3);
if (mood <= -0.3)   probability = Math.min(1, probability * 1.5);
```

最后一条是"难过的时候更适合语音"——文字安慰容易被当成客服话术。

## 六、ASR：把对方的语音变成文字

`AsrService` 走 MiMo 的 OpenAI 兼容接口，`input_audio` 传 base64：

```java
private static final String DEFAULT_BASE = "https://api.xiaomimimo.com";
private static final String DEFAULT_MODEL = "mimo-v2.5-asr";
```

识别结果会拼进上下文（标注"对方发了语音，转写为：…"），这样模型知道"这是语音不是文字"，回复语气会更自然。

## 七、踩过的坑

1. **ffmpeg 找不到**：服务以 LocalSystem 跑时 PATH 里没有 ffmpeg，报"无法转码"。解法是支持 `FFMPEG_PATH` 环境变量覆盖，并在文档里写清楚；
2. **时长/音量没卡**：早期什么样本都收，克隆出来的音色时好时坏；
3. **语音太频繁**：没有 90 分钟间隔时，模型会连续三条都发语音，对方戴耳机在地铁里很尴尬；
4. **silk 转码想自己做**：写了半天发现协议端已经处理，白干。

## 八、已知没做的

- 语音冷却时间写死 90 分钟，没有做成后台可配（`HANDOFF` 里记着这条待办）；
- 多音色只能"当前一个"，不能按聊天对象切换；
- 没有"语音条时长上限"，长文本会被合成成 60 秒以上的语音，体验不好；
- 语音和表情没有联动（发语音时不会再补一个表情）。

## 九、小结

语音这块的技术难点不在模型，在**链路完整性**：格式、质检、失败回退、发送频控，任何一环缺了，用户看到的就是"这功能时灵时不灵"。

---

### 项目地址

- **Gitee（主仓）**：https://gitee.com/menran/warm_isle
- **GitHub（镜像）**：https://github.com/Anran3366/Warm-Isle
- **官网**：https://web.mziran.cn
- **QQ 交流群**：**601921002**
- 协议：AGPL-3.0；请用小号，注意 QQ 风控。
