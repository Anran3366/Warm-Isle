---
title: 给 QQ 机器人做长期记忆（四）：用本地 embedding 补上"字面之外"
slug: memory-local-embedding
date: 2026-11-05
tags: [开源, Java, AI, QQ机器人]
summary: 用 512 维向量补「字面不匹配」
---

# 给 QQ 机器人做长期记忆（四）：用本地 embedding 补上"字面之外"

> 暖屿 Warm Isle · 会记事、会主动找你的 QQ AI 陪聊机器人 · Gitee `menran/warm_isle` · QQ 群 **601921002**
> 系列第 4 篇。项目：暖屿 Warm Isle。代码：`memory/EmbeddingClient.java`、`memory/MemoryVectorService.java`、`guard/app.py`。
> 前提：第 3 篇的二元组检索已经能跑，这篇是补它补不了的那部分。

## 一、二元组检索的盲区

用户说"今天有点难受"，记忆里写的是"她最近压力大，睡不好"。

二元组一个都对不上，`relevance = 0`，这条记忆不会被注入——但它恰恰是现在最该被想起来的。

同义改写、口语和书面语、指代（"那件事"），都是字面匹配的死角。要补这个洞，只有一条路：**语义向量**。

## 二、为什么不用云端 embedding

三个理由，按重要性排：

1. **隐私**：记忆是"妈妈住院了""我在吃药"这种内容，不该为了算个相似度发到第三方；
2. **成本**：每条记忆都要向量化一次，重算还得再来，按 token 计费不划算；
3. **可用性**：embedding 服务挂了，记忆检索不该跟着挂。

所以选本地方案：`bge-small-zh-v1.5`，ONNX 格式，约 92MB，512 维，CPU 推理，短句 10~20ms。

## 三、模型放在哪：复用已有的 imageguard

项目里本来就有一个 `imageguard` 容器（本地图片预筛，跑 CLIP/NSFW/OCR）。与其再起一个推理服务，不如在它上面加一个接口：

```python
@app.post("/embed")
async def embed(req: EmbedRequest):
    # tokenizer → onnxruntime → CLS 向量 → L2 归一化
    return {"vec": vec.tolist(), "dim": len(vec)}
```

好处是：模型加载、内存占用、健康检查都复用现成的；坏处是：图片预筛和文本向量化抢同一份内存——在 2C4G 上要留意（夜间解析知识库时会临时飙高）。

## 四、Java 侧：一个刻意"笨"的客户端

```java
public float[] embedOne(String text) {
    // 强制 HTTP/1.1：uvicorn 对 h2c 支持不完整，JDK HttpClient 默认会尝试 upgrade
    HttpClient client = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(2))
        .build();
    ...
}
```

这个 `HTTP_1_1` 是踩出来的：一开始用默认配置，请求偶尔卡住直到超时，服务端日志里什么都没有。改成 HTTP/1.1 后稳定。

客户端失败不抛异常，返回 `null`，调用方自动退回纯关键词——**向量是加分项，不是依赖项**。

## 五、向量表与"对账式"重建

```sql
CREATE TABLE memory_vectors (
  memory_id INTEGER PRIMARY KEY,
  qq_id INTEGER NOT NULL,
  dim INTEGER NOT NULL,
  vec BLOB NOT NULL,
  updated_at TEXT NOT NULL
);
```

同步策略没有用消息队列，也没有写穿，而是**定时对账**：

```java
@EventListener(ApplicationReadyEvent.class)  // 启动时
@Scheduled(fixedDelay = 10 * 60 * 1000)      // 每 10 分钟
public void reconcile() {
    // 库里多出来的记忆 → 补向量
    // 内容变了的 → 重算
    // 已删除/归档的 → 清掉
}
```

理由很实际：单账号记忆最多几百条，一次对账几十毫秒，比"写记忆时同步调 embedding + 处理失败重试"简单一个数量级，也不会因为 embedding 服务抖动而丢记忆。

代价是**最长 10 分钟的延迟**：刚写进去的记忆，10 分钟内只能靠关键词命中。

## 六、融合：不覆盖，只取更好的那个

```java
static double blend(double keyword, double cosine) {
    if (cosine < VECTOR_MIN) {          // 0.45
        return keyword;                 // 余弦太低视为无贡献
    }
    return Math.max(keyword, 0.5 * keyword + 0.5 * cosine);
}
```

两个细节：

- **`VECTOR_MIN = 0.45`**：bge-small 对无关句子的余弦通常在 0.3 左右，0.45 以上才当命中；阈值低了会把"都跟情绪有关"的句子全捞进来。
- **取 max 而不是加权平均**：关键词命中的场景（"加班"）不该被向量拉低分数；向量命中的场景（"难受"）也不该被 0 关键词拖死。

## 七、效果与边界

**有效**：换了说法也能命中（"压力大" ↔ "睡不好"），口语化表达明显改善。

**无效**：

- 否定句（"我不喜欢狗" vs "我喜欢狗"）向量几乎一样近；
- 时间指代（"上周那件事"）没有上下文，向量也救不了；
- 长记忆（>200 字）会被截断，尾部信息丢失。

## 八、如果重来一次

- 阈值 `0.45` 应该按模型校准，而不是拍脑袋：拿 100 对"相关/不相关"句子跑一遍分布，取拐点；
- 对账间隔可以按"写入后 1 分钟补一次"缩短首条延迟；
- 否定句可以加一条规则：检测到"不/没/别"时，向量分打折，靠关键词兜底。

下一篇换个话题：把这些记忆画成一片星图时，Canvas 里的数学和踩过的坑。


---

### 项目地址

- **Gitee（主仓）**：https://gitee.com/menran/warm_isle
- **GitHub（镜像）**：https://github.com/Anran3366/Warm-Isle
- **官网**：https://web.mziran.cn
- **QQ 交流群**：**601921002**（部署、记忆设计、想抄作业都可以来）
- 协议：AGPL-3.0；请用小号，注意 QQ 风控。
