<template>
  <div class="plugins-page">
    <section class="card hero">
      <div class="hero-main">
        <div class="hero-icon" aria-hidden="true">
          <el-icon :size="24"><Grid /></el-icon>
        </div>
        <div class="hero-text">
          <h2 class="hero-title">插件商店</h2>
          <p class="hero-desc">
            插件是「能力包」：装一次，所有账号按需启用。未启用时她什么都不会多，也不会多说一句话。
          </p>
        </div>
      </div>
      <div class="hero-control">
        <el-tag :type="pluginEnabled ? 'success' : 'info'" size="large">
          {{ pluginEnabled ? '插件链路已开启' : '插件链路未开启' }}
        </el-tag>
      </div>
    </section>

    <el-tabs v-model="tab" class="plugin-tabs" @tab-change="onTabChange">
      <el-tab-pane label="插件商店" name="store">
        <section class="card">
          <div class="card-head">
            <h3>插件商店</h3>
            <div class="head-actions">
              <span v-if="storeStatus.count" class="muted">{{ storeStatus.count }} 个已上架</span>
              <el-tag v-if="upgradableCount" size="small" type="warning" effect="dark">
                {{ upgradableCount }} 个可升级
              </el-tag>
              <el-button :loading="storeLoading" @click="loadStore(true)">刷新</el-button>
            </div>
          </div>

          <el-alert
            v-if="!storeStatus.enabled"
            type="info"
            :closable="false"
            title="没有配置商店地址"
            description="设置 qqbot.plugin.store.url 后，这里会出现可安装的插件。不配置也不影响已装插件。"
          />
          <el-alert
            v-else-if="storeStatus.needsPublicKey"
            type="error"
            :closable="false"
            title="商店公钥未配置，商店响应会被拒绝"
            description="把商店 /api/v1/pubkey 的 publicKey 填到 PLUGIN_STORE_PUBLIC_KEY，或显式关闭 PLUGIN_STORE_SIGNATURE_REQUIRED。"
          />
          <el-alert
            v-else-if="!storeAvailable"
            type="warning"
            :closable="false"
            :title="storeReason || '商店暂不可用'"
            description="已安装的插件不受影响，商店恢复后刷新即可。"
          />
          <el-empty
            v-else-if="!storeLoading && storePlugins.length === 0"
            description="商店里还没有上架的插件"
          />
          <el-table v-else v-loading="storeLoading" :data="storePlugins" row-key="id">
            <el-table-column label="插件" min-width="260">
              <template #default="{ row }">
                <div class="plugin-name">
                  <b>{{ row.name }}</b>
                  <el-tag size="small" effect="plain">{{ row.runtime }}</el-tag>
                  <el-tag v-if="row.installed" size="small" type="success">
                    已装 {{ row.installedVersion }}
                  </el-tag>
                  <el-tag v-if="row.upgradable" size="small" type="warning">
                    可升级 {{ row.latest }}
                  </el-tag>
                </div>
                <div class="plugin-desc">{{ row.summary }}</div>
              </template>
            </el-table-column>
            <el-table-column label="版本" width="90">
              <template #default="{ row }">{{ row.latest }}</template>
            </el-table-column>
            <el-table-column label="下载" width="80">
              <template #default="{ row }">{{ row.downloads }}</template>
            </el-table-column>
            <el-table-column label="模型" width="100">
              <template #default="{ row }">{{ row.assetsBytes ? fmtBytes(row.assetsBytes) : '-' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="160" align="right">
              <template #default="{ row }">
                <el-button text @click="openStorePreview(row)">详情</el-button>
                <el-button
                  text
                  type="primary"
                  :disabled="row.installed && !row.upgradable"
                  @click="openStorePreview(row)"
                >
                  {{ row.installed ? (row.upgradable ? '升级' : '已装') : '安装' }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>
      </el-tab-pane>

      <el-tab-pane label="已安装" name="installed">
    <section class="card">
      <div class="card-head">
        <h3>已安装</h3>
        <div class="head-actions">
          <el-upload
            :show-file-list="false"
            accept=".zip"
            :http-request="onPickFile"
            :disabled="installing"
          >
            <el-button type="primary" :loading="installing">
              安装本地 zip
            </el-button>
          </el-upload>
          <el-button :loading="healthChecking" @click="checkHealth">检查服务版本</el-button>
          <el-button :loading="loading" @click="load">刷新</el-button>
        </div>
      </div>

      <el-empty v-if="!loading && installed.length === 0" description="还没有插件。先装一个「唱歌」试试。" />

      <el-table v-else v-loading="loading" :data="installed" row-key="id" class="plugin-table">
        <el-table-column label="插件" min-width="220">
          <template #default="{ row }">
            <div class="plugin-name">
              <el-button link type="primary" class="plugin-link" @click="openDetail(row)">{{ row.name }}</el-button>
              <el-tag size="small" effect="plain">{{ row.runtime }}</el-tag>
              <el-tooltip v-if="row.revoked" :content="'商店已吊销：' + (row.revokedReason || '未说明原因') + '（签名上线前暂不阻断，建议卸载）'" placement="top">
                <el-tag size="small" type="danger" effect="dark">已拉黑</el-tag>
              </el-tooltip>
              <el-tag v-if="row.status !== 'installed'" size="small" type="danger">{{ row.status }}</el-tag>
              <el-tag v-if="storeUpgrade(row)" size="small" type="warning" effect="dark">
                可升级 {{ storeUpgrade(row)!.latest }}
              </el-tag>
              <el-tag v-if="row.remoteStatus === 'outdated'" size="small" type="warning">
                服务端 {{ row.remoteVersion || '?' }}
              </el-tag>
              <el-tag v-else-if="row.remoteStatus === 'unreachable'" size="small" type="danger">服务不可达</el-tag>
              <el-tag v-else-if="row.remoteStatus === 'unconfigured'" size="small" type="info">未配置地址</el-tag>
              <el-tag v-else-if="row.remoteStatus === 'unknown'" size="small" type="info">服务未报版本</el-tag>
            </div>
            <div class="plugin-desc">{{ row.description }}</div>
          </template>
        </el-table-column>
        <el-table-column prop="version" label="版本" width="90" />
        <el-table-column label="意图" width="140">
          <template #default="{ row }">
            <code class="intent">{{ row.intent || '-' }}</code>
          </template>
        </el-table-column>
        <el-table-column label="启用账号" min-width="220">
          <template #default="{ row }">
            <div class="bot-switches">
              <span v-for="botId in bots" :key="botId" class="bot-switch">
                <el-switch
                  :model-value="row.enabledFor.includes(botId)"
                  size="small"
                  @change="(v: string | number | boolean) => toggle(row, botId, Boolean(v))"
                />
                <span class="bot-id">{{ botId }}</span>
              </span>
              <span v-if="bots.length === 0" class="muted">暂无账号</span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="200" align="right">
          <template #default="{ row }">
            <el-button v-if="storeUpgrade(row)" text type="warning" @click="openStorePreview(storeUpgrade(row)!)">升级</el-button>
            <el-button text type="primary" @click="openConfig(row)">配置</el-button>
            <el-button text type="danger" @click="uninstall(row)">卸载</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>
      </el-tab-pane>

      <el-tab-pane label="运行记录" name="runs">
    <section class="card">
      <div class="card-head">
        <h3>最近运行</h3>
        <span class="muted">只记匿名运行信息，不含聊天内容与 QQ 号</span>
      </div>
      <el-empty v-if="runs.length === 0" description="还没有运行记录" />
      <el-table v-else :data="runs" size="small" max-height="320">
        <el-table-column prop="createdAt" label="时间" width="170" />
        <el-table-column label="插件" min-width="180">
          <template #default="{ row }">{{ row.pluginId }} <span class="muted">v{{ row.version }}</span></template>
        </el-table-column>
        <el-table-column label="结果" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ok' ? 'success' : 'danger'" size="small">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="errorCode" label="错误码" width="150" />
        <el-table-column prop="latencyMs" label="耗时(ms)" width="100" />
      </el-table>
    </section>
      </el-tab-pane>

      <el-tab-pane v-if="storeStatus.enabled" label="上架插件" name="publish">
        <section class="card publish-card">
          <div class="card-head publish-head">
            <div class="publish-title">
              <div class="publish-icon"><el-icon><UploadFilled /></el-icon></div>
              <div>
                <h3>上架新插件 / 新版本</h3>
                <p>提交后进入所有者的待审队列，通过后所有部署者可见。</p>
              </div>
            </div>
            <div class="publish-head-actions">
              <el-button size="small" @click="authorTokenVisible = true">作者中心</el-button>
              <el-button size="small" type="primary" plain @click="openAuthorApply">作者申请</el-button>
              <el-tag size="small" effect="plain" type="info">仅商店所有者审核</el-tag>
            </div>
          </div>

          <section class="author-publish">
            <div class="author-publish-head">
              <div class="author-title">
                <div class="author-step">1</div>
                <div>
                  <h4>作者发布</h4>
                  <p>B 部署在这里提交，插件只会进入 A 的待审队列。</p>
                </div>
              </div>
              <el-tag size="small" type="info" effect="plain">B → A 审核</el-tag>
            </div>
            <div class="author-grid">
              <div class="author-card">
                <div class="author-card-title">作者 token</div>
                <div class="author-token-line">
                  <el-input v-model="authorToken" type="password" show-password placeholder="A 审核通过后自动填入，也可以手动填写" />
                  <el-button @click="saveAuthorToken">保存</el-button>
                </div>
                <div class="author-help">
                  还没有 token？
                  <el-link type="primary" :underline="false" @click="openAuthorApply">申请作者 token</el-link>
                </div>
                <div v-if="authorApplication" class="author-app-state">
                  <el-tag :type="authorApplication.status === 'approved' ? 'success' : 'warning'" size="small">
                    #{{ authorApplication.id }} · {{ authorApplication.status === 'approved' ? '已通过' : '待 A 审核' }}
                  </el-tag>
                  <span class="muted">命名空间 {{ authorApplication.namespace }}</span>
                </div>
              </div>
              <div class="author-card">
                <div class="author-card-title">上传到 A</div>
                <div class="author-mode-row">
                  <el-radio-group v-model="authorMode" size="small">
                    <el-radio-button value="normal">普通插件 zip</el-radio-button>
                    <el-radio-button value="bundle">release bundle</el-radio-button>
                  </el-radio-group>
                  <el-input v-if="authorMode === 'bundle'" v-model="authorPluginId" placeholder="插件 id，例如 yourname.cover" />
                </div>
                <input ref="authorInput" type="file" accept=".zip" hidden @change="onAuthorFile" />
                <div class="author-file-row">
                  <el-button plain @click="authorInput?.click()">选择 zip</el-button>
                  <span class="author-file-name" :title="authorFile?.name">{{ authorFile?.name || '未选择文件' }}</span>
                  <el-button type="primary" :loading="authorUploading" @click="authorUpload">上传到 A 审核</el-button>
                </div>
                <el-alert v-if="authorResult" :title="authorResult.text" :type="authorResult.ok ? 'success' : 'error'" :closable="false" show-icon />
              </div>
            </div>
          </section>

          <div v-if="storeStatus.canPublish" class="owner-publish">
            <div class="owner-publish-label">所有者直接发布（仅 A 本机）</div>
          <div class="publish-grid">
            <div class="publish-main">
              <div
                class="publish-drop"
                :class="{ 'has-file': publishFile }"
                @click="publishInput?.click()"
                @dragover.prevent
                @drop.prevent="onDropPublish"
              >
                <input ref="publishInput" type="file" accept=".zip" hidden @click.stop @change="onPublishFile" />
                <div class="drop-icon"><el-icon><UploadFilled /></el-icon></div>
                <strong>{{ publishFile ? '已选择插件包' : '把插件 zip 拖到这里' }}</strong>
                <p>{{ publishFile ? '点击可重新选择，或拖入新的 zip' : '也可以点击选择文件，只支持 .zip' }}</p>
              </div>

              <div v-if="publishFile" class="publish-file">
                <div class="file-badge">ZIP</div>
                <div class="file-info">
                  <div class="file-name" :title="publishFile.name">{{ publishFile.name }}</div>
                  <div class="file-meta">{{ fmtBytes(publishFile.size) }} · 等待提交体检</div>
                </div>
                <el-button text size="small" @click.stop="clearPublish">移除</el-button>
              </div>

              <div class="publish-actions">
                <el-button
                  type="primary"
                  size="large"
                  :loading="publishing"
                  :disabled="!publishFile"
                  @click="doPublish"
                >
                  {{ publishing ? '正在上传并体检…' : '提交并体检' }}
                </el-button>
                <span class="publish-hint">体检通过才会进入待审队列</span>
              </div>

              <el-alert
                v-if="publishResult"
                class="publish-result"
                :type="publishResult.ok ? 'success' : 'error'"
                :closable="false"
                show-icon
                :title="publishResult.ok ? '提交成功，等待所有者审核' : '提交失败'"
                :description="publishResult.text"
              />
            </div>

            <aside class="publish-side">
              <h4>上架前检查</h4>
              <ul class="publish-checklist">
                <li><span>✓</span>根目录有 <code>manifest.json</code></li>
                <li><span>✓</span>id 带命名空间，版本是 semver</li>
                <li><span>✓</span>不含可执行文件，素材在包内</li>
                <li><span>✓</span>README 写明用法与权限</li>
              </ul>

              <div class="publish-flow">
                <span>1 上传</span><i>→</i><span>2 所有者审核</span><i>→</i><span>3 部署者可见</span>
              </div>

              <a
                class="publish-doc"
                href="https://web.example.com/blog/post/warm-isle-plugin-dev-manual"
                target="_blank"
                rel="noopener"
              >
                查看插件开发手册 →
              </a>
            </aside>
          </div>
          </div>
        </section>

        <el-dialog v-model="authorApplyVisible" title="申请作者 token" width="520px">
          <p class="muted" style="margin-top:0">A 主机审核通过后，token 会自动出现在“上架插件”页。</p>
          <el-input v-model="authorApplyForm.name" placeholder="显示名称" style="margin-bottom:8px" />
          <el-input v-model="authorApplyForm.namespace" placeholder="命名空间（可留空，自动生成）" style="margin-bottom:8px" />
          <el-input v-model="authorApplyForm.account" placeholder="账号 / 联系方式，例如 QQ、邮箱或 Gitee" style="margin-bottom:8px" />
          <el-input v-model="authorApplyForm.contact" placeholder="补充联系方式（可选）" style="margin-bottom:8px" />
          <el-input v-model="authorApplyForm.reason" type="textarea" :rows="2" placeholder="想做什么插件（可选）" />
          <template #footer>
            <el-button @click="authorApplyVisible = false">取消</el-button>
            <el-button type="primary" :loading="authorApplying" @click="submitAuthorApply">提交申请</el-button>
          </template>
        </el-dialog>

        <el-dialog v-model="authorTokenVisible" title="作者中心 · 已有 token" width="520px">
          <p class="muted" style="margin-top:0">把 A 审核后给你的作者 token 填在这里。它只在本机保存，用来上传到 A。</p>
          <el-input v-model="authorToken" type="password" show-password placeholder="作者 token" />
          <template #footer>
            <el-button @click="authorTokenVisible = false">取消</el-button>
            <el-button type="primary" @click="saveAuthorToken(); authorTokenVisible = false">保存</el-button>
          </template>
        </el-dialog>
      </el-tab-pane>

      <el-tab-pane v-if="storeStatus.canReview" label="上架审核" name="review">
        <section class="card" style="margin-bottom:14px">
          <div class="card-head">
            <h3>作者申请</h3>
            <el-button size="small" :loading="applicationsLoading" @click="loadApplications">刷新</el-button>
          </div>
          <el-empty v-if="!applicationsLoading && applications.length === 0" description="没有作者申请" />
          <el-table v-else v-loading="applicationsLoading" :data="applications" size="small">
            <el-table-column prop="name" label="名称" width="130" />
            <el-table-column prop="namespace" label="命名空间" width="130" />
            <el-table-column prop="account" label="账号" min-width="150" />
            <el-table-column prop="contact" label="联系方式" min-width="150" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }"><el-tag size="small">{{ row.status }}</el-tag></template>
            </el-table-column>
            <el-table-column label="操作" width="150" align="right">
              <template #default="{ row }">
                <template v-if="row.status === 'pending'">
                  <el-button text type="primary" @click="reviewApplication(row, 'approve')">通过</el-button>
                  <el-button text type="danger" @click="reviewApplication(row, 'reject')">拒绝</el-button>
                </template>
              </template>
            </el-table-column>
          </el-table>
        </section>

        <section class="card" style="margin-bottom:14px">
          <div class="card-head">
            <h3>对象存储（MinIO）</h3>
            <el-button size="small" :loading="minioLoading" @click="loadMinioStorage">刷新</el-button>
          </div>
          <div v-if="minioLoading" class="muted">读取中…</div>
          <template v-else-if="minioStorage?.ok">
            <el-descriptions :column="3" border size="small">
              <el-descriptions-item label="总计">
                {{ minioStorage.total.objects }} 个 / {{ fmtBytes(minioStorage.total.bytes) }}
              </el-descriptions-item>
              <el-descriptions-item v-for="b in minioStorage.buckets" :key="b.name"
                                    :label="b.name === 'quarantine' ? '待审/隔离' : b.name === 'assets' ? '模型/资产' : '已上架'">
                {{ b.objects }} 个 / {{ fmtBytes(b.bytes) }}
              </el-descriptions-item>
            </el-descriptions>
            <el-table :data="minioStorage.items" size="small" max-height="260" style="margin-top:10px">
              <el-table-column label="桶" width="100">
                <template #default="{ row }">
                  <el-tag size="small" :type="row.bucket === 'approved' ? 'success' : 'warning'">
                    {{ row.bucket }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column prop="key" label="对象" min-width="220" show-overflow-tooltip />
              <el-table-column label="大小" width="90">
                <template #default="{ row }">{{ fmtBytes(row.size) }}</template>
              </el-table-column>
              <el-table-column label="时间" width="160">
                <template #default="{ row }">{{ fmtTime(row.lastModified) }}</template>
              </el-table-column>
            </el-table>
            <p class="muted" style="margin:8px 0 0">
              最近 {{ minioStorage.items.length }} 个对象；完整列表可刷新查看。
            </p>
          </template>
          <el-alert v-else type="warning" :closable="false" title="MinIO 未启用或统计失败" />
        </section>

        <section class="card" style="margin-bottom:14px">
          <div class="card-head">
            <h3>模型/资产</h3>
            <div>
              <el-button size="small" type="primary" @click="openAssetUpload">上传资产</el-button>
              <el-button size="small" :loading="assetsLoading" @click="loadAssets">刷新</el-button>
            </div>
          </div>
          <el-empty v-if="!assetsLoading && assetRows.length === 0" description="还没有模型资产" />
          <el-table v-else v-loading="assetsLoading" :data="assetRows" size="small">
            <el-table-column prop="pluginId" label="插件" width="140" />
            <el-table-column prop="name" label="文件" min-width="220" show-overflow-tooltip />
            <el-table-column label="大小" width="100">
              <template #default="{ row }">{{ fmtBytes(row.size) }}</template>
            </el-table-column>
            <el-table-column label="sha256" width="150">
              <template #default="{ row }"><code class="addr">{{ (row.sha256 || '').slice(0, 12) }}…</code></template>
            </el-table-column>
            <el-table-column label="操作" width="150" align="right">
              <template #default="{ row }">
                <el-link :href="row.url" target="_blank" type="primary" style="margin-right:10px">下载</el-link>
                <el-button text type="danger" @click="deleteAsset(row)">删除</el-button>
              </template>
            </el-table-column>
          </el-table>
          <p class="muted" style="margin:8px 0 0">
            模型资产不放进插件 zip；删除后引用它的 service 插件需要重新上传。
          </p>
        </section>

        <section class="card">
          <div class="card-head">
            <h3>待审核</h3>
            <el-button size="small" :loading="pendingLoading" @click="loadPending">刷新</el-button>
          </div>
          <el-empty v-if="!pendingLoading && pending.length === 0" description="没有待审插件" />
          <el-table v-else v-loading="pendingLoading" :data="pending" size="small">
            <el-table-column prop="pluginId" label="插件" min-width="170" />
            <el-table-column prop="version" label="版本" width="90" />
            <el-table-column label="来源" min-width="150">
              <template #default="{ row }">{{ row.publisher || '部署实例' }}</template>
            </el-table-column>
            <el-table-column label="提交时间" width="175">
              <template #default="{ row }">{{ fmtTime(row.submittedAt) }}</template>
            </el-table-column>
            <el-table-column label="操作" width="150" align="right">
              <template #default="{ row }">
                <el-button text type="primary" @click="reviewItem(row, 'approve')">通过</el-button>
                <el-button text type="danger" @click="reviewItem(row, 'reject')">驳回</el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>
      </el-tab-pane>
    </el-tabs>

    <el-dialog v-model="assetUploadVisible" title="上传模型/资产" width="560px">
      <el-form label-width="90px">
        <el-form-item label="插件 id">
          <el-input v-model="assetPluginId" placeholder="nuanyu.cover" />
        </el-form-item>
        <el-form-item label="文件名">
          <el-input v-model="assetName" placeholder="models/model.pth" />
        </el-form-item>
        <el-form-item label="文件">
          <input type="file" @change="onAssetFile" />
        </el-form-item>
      </el-form>
      <el-progress v-if="assetUploading" :percentage="assetProgress" />
      <el-alert
        v-if="assetResult"
        type="success"
        :closable="false"
        title="上传完成"
        :description="`${fmtBytes(assetResult.size)} · ${assetResult.sha256}`"
        style="margin-top: 12px"
      />
      <pre v-if="assetResult" class="scan-log" style="margin-top: 8px">{{ assetResult.url }}</pre>
      <template #footer>
        <el-button @click="assetUploadVisible = false">关闭</el-button>
        <el-button type="primary" :loading="assetUploading" :disabled="!assetFile" @click="uploadAsset">
          开始上传
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="serviceLogVisible" title="服务日志" width="720px">
      <pre class="scan-log">{{ serviceLogText }}</pre>
    </el-dialog>

    <el-dialog v-model="scanVisible" title="镜像扫描" width="720px">
      <div v-if="scanLoading" class="muted">扫描中… 首次需要下载 Trivy DB，可能 1~2 分钟。</div>
      <template v-else-if="scanResult">
        <el-alert
          :type="scanResult.ok ? 'success' : 'warning'"
          :closable="false"
          :title="scanResult.ok ? '扫描通过' : '发现 HIGH/CRITICAL 或扫描失败'"
          :description="'镜像 ' + (scanResult.image || '') + ' · exit ' + (scanResult.exitCode ?? '-')"
        />
        <pre class="scan-log">{{ scanCleanLogs }}</pre>
      </template>
    </el-dialog>

    <el-dialog v-model="storePreviewVisible" :title="storePreview?.upgrading ? '升级插件' : '插件详情 / 安装'" width="560px">
      <div v-if="storePreview">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="插件">
            {{ storePreview.manifest?.name || storePreview.pluginId }}
            <code>{{ storePreview.pluginId }}</code>
          </el-descriptions-item>
          <el-descriptions-item label="版本">
            {{ storePreview.version }}（{{ storePreview.manifest?.runtime || '-' }}）
          </el-descriptions-item>
          <el-descriptions-item label="运行环境">
            {{ storePreview.manifest?.requirements || runtimeHint(storePreview.manifest) }}
          </el-descriptions-item>
          <el-descriptions-item v-if="storePreview.manifest?.compat?.minHostVersion" label="最低宿主">
            {{ storePreview.manifest.compat.minHostVersion }}
          </el-descriptions-item>
          <el-descriptions-item v-if="storePreview.manifest?.local?.endpointHint" label="本机服务">
            <code>{{ storePreview.manifest.local.endpointHint }}</code>
            <div class="muted">需要你自行部署；装完在「已安装 → 插件详情」填地址。</div>
          </el-descriptions-item>
          <el-descriptions-item label="可配置项">
            <div v-if="!storePreview.manifest?.config?.length" class="muted">没有可调项；参数写在 manifest 里。</div>
            <div v-for="c in storePreview.manifest?.config || []" :key="c.key" class="config-line">
              <b>{{ c.label || c.key }}</b>
              <code>{{ c.key }}</code>
              <span class="muted">{{ c.type || 'text' }} · 默认 {{ c.default ?? '—' }}</span>
              <div class="muted">{{ c.description }}</div>
            </div>
          </el-descriptions-item>
          <el-descriptions-item label="意图">{{ storePreview.manifest?.intent || '-' }}</el-descriptions-item>
          <el-descriptions-item label="联网">
            {{ (storePreview.manifest?.outbound || []).join('、') || '不联网' }}
          </el-descriptions-item>
          <el-descriptions-item label="写记忆">
            {{ storePreview.manifest?.memoryWrite && storePreview.manifest.memoryWrite !== 'none'
              ? '会写「我做过的事」，每天最多 5 条'
              : '不写' }}
          </el-descriptions-item>
          <el-descriptions-item label="发语音">
            {{ storePreview.manifest?.returnsAudio ? '会发语音条' : '不发语音' }}
          </el-descriptions-item>
          <el-descriptions-item label="包大小">{{ fmtBytes(storePreview.size) }}</el-descriptions-item>
          <el-descriptions-item v-if="storeAssetsBytes" label="模型资产">
            {{ fmtBytes(storeAssetsBytes) }}
          </el-descriptions-item>
          <el-descriptions-item v-if="storePreview.changelog" label="更新说明">
            <pre class="changelog">{{ storePreview.changelog }}</pre>
          </el-descriptions-item>
          <el-descriptions-item label="校验值">
            <code class="addr">{{ (storePreview.sha256 || '').slice(0, 16) }}…</code>
          </el-descriptions-item>
        </el-descriptions>
        <el-alert
          v-if="storePreview.ok === false"
          style="margin-top: 12px"
          type="error"
          :closable="false"
          title="这个包没通过校验"
          :description="(storePreview.issues || []).map((i: any) => i.message).join('；')"
        />
        <p class="preview-note">装完默认不启用，需要在「已安装」里打开对应账号的开关。</p>
        <p v-if="storePreview?.upgrading" class="preview-note">
          升级只替换本地包与 manifest；hosted 的代码在作者服务器上，local 的服务需要按 SETUP 自行更新。
        </p>
      </div>
      <template #footer>
        <el-button @click="storePreviewVisible = false">取消</el-button>
        <el-button
          type="primary"
          :loading="storeInstalling"
          :disabled="storePreview?.ok === false"
          @click="confirmStoreInstall"
        >
          {{ storePreview?.upgrading ? '确认升级' : '确认安装' }}
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="previewVisible" title="安装确认" width="520px">
      <div v-if="preview">
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="插件">{{ preview.name }} <code>{{ preview.id }}</code></el-descriptions-item>
          <el-descriptions-item label="版本">{{ preview.version }}（{{ preview.runtime }}）</el-descriptions-item>
          <el-descriptions-item label="意图">{{ preview.intent || '-' }}</el-descriptions-item>
          <el-descriptions-item label="联网">
            {{ preview.outbound.length ? preview.outbound.join('、') : '不联网' }}
          </el-descriptions-item>
          <el-descriptions-item label="写记忆">
            {{ preview.memoryWrite === 'none' ? '不写' : '会写「我做过的事」，每天最多 5 条' }}
          </el-descriptions-item>
        </el-descriptions>
        <p class="preview-note">装完默认不启用，需要在上表里打开。</p>
      </div>
      <template #footer>
        <el-button @click="previewVisible = false">取消</el-button>
        <el-button type="primary" :loading="installing" @click="confirmInstall">确认安装</el-button>
      </template>
    </el-dialog>

    <el-drawer v-model="detailVisible" :title="detailTitle" size="600px" class="detail-drawer">
      <div v-loading="detailLoading" class="detail-body">
        <template v-if="detail">
          <el-alert
            v-if="detail.revoked"
            type="error"
            :closable="false"
            title="这个插件已被商店吊销"
            :description="(detail.revokedReason || '未说明原因') + '。签名机制上线前暂不阻断触发，但建议尽快卸载。'"
            class="revoked-alert"
          />
          <div class="detail-section">
            <h4>基本信息</h4>
            <el-descriptions :column="1" size="small" border>
              <el-descriptions-item label="标识"><code>{{ detail.id }}</code></el-descriptions-item>
              <el-descriptions-item label="版本">{{ detail.version }}</el-descriptions-item>
              <el-descriptions-item label="运行形态">{{ runtimeLabel }}</el-descriptions-item>
              <el-descriptions-item label="作者">{{ detail.manifest?.author?.name || '-' }}</el-descriptions-item>
              <el-descriptions-item label="许可">{{ detail.manifest?.license || '-' }}</el-descriptions-item>
              <el-descriptions-item label="来源">{{ detail.source === 'upload' ? '本地上传' : detail.source }}</el-descriptions-item>
              <el-descriptions-item label="给谁开了">{{ enabledText }}</el-descriptions-item>
              <el-descriptions-item label="校验值">
                <code class="addr">{{ (detail.sha256 || '').slice(0, 16) }}…</code>
              </el-descriptions-item>
            </el-descriptions>
          </div>

          <div ref="configSection" class="detail-section">
            <h4>配置</h4>
            <el-descriptions :column="1" size="small" border>
              <el-descriptions-item label="运行形态">{{ runtimeLabel }}</el-descriptions-item>
              <el-descriptions-item label="连接方式">{{ connectionType }}</el-descriptions-item>
              <el-descriptions-item v-for="r in endpointRows" :key="r.label" :label="r.label">
                <code class="addr">{{ r.value }}</code>
              </el-descriptions-item>
              <el-descriptions-item label="联网白名单">
                {{ outbound.length ? outbound.join('、') : '不联网' }}
              </el-descriptions-item>
              <el-descriptions-item label="额度">
                每人每天 {{ detail.manifest?.quota?.perUserPerDay ?? '不限' }} 次 · 全局每小时
                {{ detail.manifest?.quota?.globalPerHour ?? '不限' }} 次
              </el-descriptions-item>
              <el-descriptions-item label="语音">{{ voiceText }}</el-descriptions-item>
              <el-descriptions-item label="写记忆">{{ memoryWriteText }}</el-descriptions-item>
              <el-descriptions-item label="装在哪"><code class="addr">{{ detail.dir }}</code></el-descriptions-item>
            </el-descriptions>

            <div v-if="detail.manifest?.runtime === 'service'" style="margin-bottom: 12px">
              <el-alert
                type="success"
                :closable="false"
                :title="'服务地址：' + (detail.endpoint || '启动中…')"
                description="由宿主 service-agent 自动启动容器、分配端口并写入；不需要手填地址。停用插件会停止容器。"
              />
              <div style="margin-top: 8px">
                <el-button size="small" :loading="scanLoading" @click="scanService">扫描镜像</el-button>
                <el-button size="small" :loading="serviceStatusLoading" @click="refreshServiceStatus">刷新状态</el-button>
                <el-button size="small" :loading="serviceLogLoading" @click="openServiceLogs">日志</el-button>
                <el-button size="small" type="warning" plain @click="restartService">重启容器</el-button>
                <span class="muted" style="margin-left: 10px">
                  数据 {{ serviceDataBytes ? fmtBytes(serviceDataBytes) : '读取中…' }}
                </span>
              </div>
              <div style="margin-top: 6px">
                <el-link
                  v-if="detail.endpoint"
                  :href="'/api/plugins/' + detail.id + '/service/'"
                  target="_blank"
                  type="primary"
                >
                  打开服务页（上传想唱的歌）
                </el-link>
                <el-checkbox v-model="purgeData" style="margin-left: 16px">
                  卸载时同时删除服务数据
                </el-checkbox>
              </div>
            </div>
            <div v-if="detail.manifest?.runtime === 'local'" class="endpoint-editor">
              <div class="endpoint-row">
                <el-input
                  v-model="endpointInput"
                  size="small"
                  placeholder="http://host.docker.internal:34001"
                />
                <el-button size="small" :loading="endpointTesting" @click="testEndpoint">
                  测试连接
                </el-button>
                <el-button size="small" type="primary" :loading="endpointSaving" @click="saveEndpoint">
                  保存
                </el-button>
              </div>
              <p class="detail-note">
                宿主只调用这个地址，不会启动或管理进程。宿主机上的服务填
                <code>http://host.docker.internal:端口</code>，兄弟容器填
                <code>http://容器名:端口</code>。保存前会先请求一次健康检查。
              </p>
            </div>

            <p v-if="!endpointRows.length" class="detail-note">
              <template v-if="detail.manifest?.runtime === 'data'">
                数据型插件：素材（音频 / 图片 / 文本）全部在包里，运行时不连任何外部服务，没有需要填写的地址。
              </template>
              <template v-else>这个插件不需要填写地址。</template>
            </p>

            <h5 class="sub-head">可调项（{{ configFields.length }}）</h5>
            <el-table v-if="configFields.length" :data="configFields" size="small" border>
              <el-table-column label="配置" min-width="130">
                <template #default="{ row }">
                  <b>{{ row.label || row.key }}</b>
                  <div class="muted">{{ row.key }}</div>
                </template>
              </el-table-column>
              <el-table-column label="类型" width="80">
                <template #default="{ row }">{{ row.type || 'text' }}</template>
              </el-table-column>
              <el-table-column label="默认值" width="90">
                <template #default="{ row }">{{ fmtDefault(row) }}</template>
              </el-table-column>
            </el-table>
            <p v-else class="detail-note">
              这个插件没有声明可调项：所有参数都写死在包内 manifest.json 里，后台没有可改的项。
            </p>

            <div v-if="configFields.length" class="plugin-config-form">
              <div v-for="f in configFields" :key="f.key" class="config-row">
                <label>{{ f.label || f.key }}</label>
                <div class="config-control">
                  <el-select
                    v-if="f.type === 'users'"
                    v-model="configValues[f.key]"
                    multiple
                    filterable
                    collapse-tags
                    placeholder="选择聊过天的人"
                    style="width: 100%"
                  >
                    <el-option
                      v-for="u in pluginUsers"
                      :key="u.qqId"
                      :label="`${u.name}（${u.qqId}）`"
                      :value="Number(u.qqId)"
                    />
                  </el-select>
                  <el-select
                    v-else-if="f.type === 'user'"
                    v-model="configValues[f.key]"
                    filterable
                    placeholder="选择聊过天的人"
                    style="width: 100%"
                  >
                    <el-option
                      v-for="u in pluginUsers"
                      :key="u.qqId"
                      :label="`${u.name}（${u.qqId}）`"
                      :value="Number(u.qqId)"
                    />
                  </el-select>
                  <el-select
                    v-else-if="f.type === 'select'"
                    v-model="configValues[f.key]"
                    style="width: 100%"
                  >
                    <el-option
                      v-for="o in (f.options || [])"
                      :key="o.value"
                      :label="o.label || o.value"
                      :value="o.value"
                    />
                  </el-select>
                  <el-switch v-else-if="f.type === 'switch'" v-model="configValues[f.key]" />
                  <el-input-number
                    v-else-if="f.type === 'number'"
                    v-model="configValues[f.key]"
                    :min="f.min ?? undefined"
                    :max="f.max ?? undefined"
                  />
                  <el-input
                    v-else-if="f.type === 'textarea'"
                    v-model="configValues[f.key]"
                    type="textarea"
                    :rows="3"
                  />
                  <el-input v-else v-model="configValues[f.key]" />
                  <div v-if="f.description" class="muted">{{ f.description }}</div>
                </div>
              </div>
              <el-button type="primary" size="small" :loading="configSaving" @click="savePluginConfig">
                保存配置
              </el-button>
            </div>

            <template v-if="dataTables.length">
              <h5 class="sub-head">数据（{{ tableTotal }} 条）</h5>
              <el-tabs v-model="activeTable" @tab-change="loadRows">
                <el-tab-pane
                  v-for="t in dataTables"
                  :key="t.name"
                  :label="t.label || t.name"
                  :name="t.name"
                />
              </el-tabs>
              <el-empty v-if="!tableRows.length" description="还没有记录" :image-size="60" />
              <el-table v-else :data="tableRows" size="small" border>
                <el-table-column
                  v-for="c in displayColumns"
                  :key="c.name"
                  :label="c.label || c.name"
                  show-overflow-tooltip
                >
                  <template #default="{ row }">{{ cell(row, c) }}</template>
                </el-table-column>
                <el-table-column label="操作" width="80">
                  <template #default="{ row }">
                    <el-button text size="small" @click="openRecord(row)">查看</el-button>
                  </template>
                </el-table-column>
              </el-table>
            </template>

            <template v-if="schedules.length">
              <h5 class="sub-head">定时任务</h5>
              <div v-for="s in schedules" :key="s.scheduleId" class="schedule-row">
                <div>
                  <b>{{ s.scheduleId }}</b>
                  <span class="muted"> {{ s.cron }} · {{ s.scope }} · {{ s.enabled ? '启用' : '停用' }}</span>
                </div>
                <div>
                  <el-button size="small" :loading="runningSchedule" @click="runSchedule(s, true)">预览</el-button>
                  <el-button size="small" type="primary" :loading="runningSchedule" @click="runSchedule(s, false)">
                    立即发送
                  </el-button>
                </div>
              </div>
            </template>

            <div v-if="(detail.manifest?.imports || []).length" ref="importSection">
              <h5 class="sub-head">导入记录（{{ importRecords.length }}）</h5>
              <div class="import-head">
                <span class="muted">上传聊天记录，审核后只对指定 QQ 生效</span>
                <el-button size="small" type="primary" @click="openImportDialog">+ 新增记录</el-button>
              </div>
              <el-empty v-if="!importRecords.length" description="还没有导入记录" :image-size="60" />
              <el-table v-else :data="importRecords" size="small" border>
                <el-table-column label="QQ" min-width="120">
                  <template #default="{ row }">{{ importUserName(row.targetQq) }}</template>
                </el-table-column>
                <el-table-column prop="title" label="来源" min-width="110" show-overflow-tooltip />
                <el-table-column label="消息数" width="70" prop="messageCount" />
                <el-table-column label="人设" min-width="100">
                  <template #default="{ row }">{{ row.personaName || '未检测到' }}</template>
                </el-table-column>
                <el-table-column label="状态" width="90">
                  <template #default="{ row }">
                    <el-tag size="small" :type="row.status === 'applied' ? 'success' : 'info'">
                      {{ importStatusText(row.status) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column label="进度" width="100">
                  <template #default="{ row }">
                    <el-progress
                      v-if="row.status === 'queued' || row.status === 'extracting'"
                      :percentage="row.progress || 0"
                      :stroke-width="6"
                    />
                    <span v-else class="muted">{{ row.stage || '-' }}</span>
                  </template>
                </el-table-column>
                <el-table-column label="启用" width="70">
                  <template #default="{ row }">
                    <el-switch
                      :model-value="row.enabled"
                      :disabled="!row.personaId"
                      @change="toggleImport(row)"
                    />
                  </template>
                </el-table-column>
                <el-table-column prop="createdAt" label="时间" width="140" />
              </el-table>
            </div>

            <template v-if="assetsRows.length">
              <h5 class="sub-head">包内素材（{{ assetsRows.length }}）</h5>
              <el-table :data="assetsRows" size="small" border>
                <el-table-column prop="name" label="名称" width="110" />
                <el-table-column label="文件" min-width="170">
                  <template #default="{ row }"><code class="addr">{{ row.file }}</code></template>
                </el-table-column>
                <el-table-column label="时长" width="70">
                  <template #default="{ row }">
                    {{ row.durationMs ? Math.round(row.durationMs / 1000) + 's' : '-' }}
                  </template>
                </el-table-column>
              </el-table>
            </template>
          </div>

          <div class="detail-section">
            <h4>怎么触发</h4>
            <el-descriptions :column="1" size="small" border>
              <el-descriptions-item label="意图">{{ detail.manifest?.intent?.id || '-' }}</el-descriptions-item>
              <el-descriptions-item label="会接这些话">
                <span class="example-chips">
                  <el-tag v-for="ex in examples" :key="ex" size="small" effect="plain">{{ ex }}</el-tag>
                  <span v-if="!examples.length" class="muted">-</span>
                </span>
              </el-descriptions-item>
            </el-descriptions>
            <div v-if="actions.length" class="action-list">
              <div v-for="a in actions" :key="a.name" class="action-item">
                <div class="action-head">
                  <code>{{ a.name }}</code>
                  <span class="muted">{{ (a.returns || ['text']).join(' + ') }}</span>
                  <span class="muted">超时 {{ a.timeoutMs || 15000 }}ms</span>
                </div>
                <div class="action-desc">{{ a.description }}</div>
                <div v-if="paramsOf(a).length" class="action-params">
                  <el-tag
                    v-for="p in paramsOf(a)"
                    :key="p.name"
                    size="small"
                    :type="p.required ? 'warning' : 'info'"
                    effect="plain"
                  >
                    {{ p.name }}{{ p.required ? '（必填）' : '（可选）' }}
                  </el-tag>
                </div>
              </div>
            </div>
          </div>

          <div v-if="catalogEntries.length" class="detail-section">
            <h4>能做什么（{{ catalogEntries.length }} 项）</h4>
            <el-table :data="catalogEntries" size="small" border>
              <el-table-column prop="value" label="名称" width="120" />
              <el-table-column label="也认这些叫法" min-width="150">
                <template #default="{ row }">{{ (row.aliases || []).join('、') || '-' }}</template>
              </el-table-column>
              <el-table-column label="时长" width="72">
                <template #default="{ row }">
                  {{ row.durationMs ? Math.round(row.durationMs / 1000) + 's' : '-' }}
                </template>
              </el-table-column>
            </el-table>
          </div>

          <div class="detail-section">
            <h4>权限（{{ pluginPermissions.length }}）</h4>
            <div v-if="pluginPermissions.length" class="perm-list">
              <div
                v-for="p in pluginPermissions"
                :key="p.key"
                class="perm-item"
                :class="`lv-${p.level || 'low'}`"
              >
                <div class="perm-head">
                  <b>{{ p.label || p.key }}</b>
                  <el-tag size="small" effect="plain" type="info">
                    {{ p.phase === 'install' ? '安装时说明' : '启用时确认' }}
                  </el-tag>
                </div>
                <div class="perm-detail">{{ p.detail }}</div>
              </div>
            </div>
            <p v-else class="detail-note">
              这个插件不联网、不写记忆、不连本机服务，启用时不需要额外确认。
            </p>

            <el-descriptions v-if="ackEntries.length" :column="1" size="small" border class="ack-table">
              <el-descriptions-item v-for="[bid, st] in ackEntries" :key="bid" :label="`账号 ${bid}`">
                <el-tag size="small" effect="plain" :type="st.enabled ? 'success' : 'info'">
                  {{ st.enabled ? '已启用' : '未启用' }}
                </el-tag>
                <el-tag
                  size="small"
                  effect="plain"
                  :type="st.confirmed ? 'success' : 'danger'"
                  style="margin-left: 6px"
                >
                  {{ st.confirmed ? '权限已确认' : '权限待确认' }}
                </el-tag>
              </el-descriptions-item>
            </el-descriptions>

            <p v-if="detail.privacyMode" class="detail-note">
              当前已开启隐私模式：联网型和本机服务型插件不可启用。
            </p>
          </div>

          <div class="detail-section">
            <h4>版本与回滚</h4>
            <el-table v-if="versionRows.length" :data="versionRows" size="small" border>
              <el-table-column label="版本" width="130">
                <template #default="{ row }">
                  <span>{{ row.version }}</span>
                  <el-tag v-if="row.current" size="small" type="success" effect="plain" style="margin-left: 4px">
                    当前
                  </el-tag>
                  <el-tag v-else-if="row.previous" size="small" type="warning" effect="plain" style="margin-left: 4px">
                    可回滚
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="大小" width="90">
                <template #default="{ row }">{{ fmtBytes(row.sizeBytes) }}</template>
              </el-table-column>
              <el-table-column label="留在磁盘上的时间" min-width="150">
                <template #default="{ row }">{{ fmtTime(row.modifiedAt) }}</template>
              </el-table-column>
            </el-table>
            <div class="version-actions">
              <el-button
                size="small"
                :disabled="!canRollback"
                :loading="rollingBack"
                @click="rollback"
              >
                回滚到上一版
              </el-button>
              <span class="muted">
                旧版本保留 {{ versionsInfo?.keepDays ?? 7 }} 天；回滚只切代码，不动记忆
              </span>
            </div>
          </div>

        </template>
      </div>
      <el-dialog v-model="configDialogVisible" title="插件配置" width="580px">
        <div v-if="configLoading" class="muted">读取配置中…</div>
        <div v-else-if="!configFields.length" class="muted">这个插件没有声明可配置项。</div>
        <div v-else class="plugin-config-form">
          <div v-for="f in configFields" :key="f.key" class="config-row">
            <label>{{ f.label || f.key }}</label>
            <div class="config-control">
              <el-select
                v-if="f.type === 'users'"
                v-model="configValues[f.key]"
                multiple
                filterable
                collapse-tags
                placeholder="选择聊过天的人"
                style="width: 100%"
              >
                <el-option
                  v-for="u in pluginUsers"
                  :key="u.qqId"
                  :label="`${u.name}（${u.qqId}）`"
                  :value="Number(u.qqId)"
                />
              </el-select>
              <el-select
                v-else-if="f.type === 'user'"
                v-model="configValues[f.key]"
                filterable
                placeholder="选择聊过天的人"
                style="width: 100%"
              >
                <el-option
                  v-for="u in pluginUsers"
                  :key="u.qqId"
                  :label="`${u.name}（${u.qqId}）`"
                  :value="Number(u.qqId)"
                />
              </el-select>
              <el-select
                v-else-if="f.type === 'select'"
                v-model="configValues[f.key]"
                style="width: 100%"
              >
                <el-option
                  v-for="o in (f.options || [])"
                  :key="o.value"
                  :label="o.label || o.value"
                  :value="o.value"
                />
              </el-select>
              <el-switch v-else-if="f.type === 'switch'" v-model="configValues[f.key]" />
              <el-input-number
                v-else-if="f.type === 'number'"
                v-model="configValues[f.key]"
                :min="f.min ?? undefined"
                :max="f.max ?? undefined"
              />
              <el-input
                v-else-if="f.type === 'textarea'"
                v-model="configValues[f.key]"
                type="textarea"
                :rows="3"
              />
              <el-input v-else v-model="configValues[f.key]" />
              <div v-if="f.description" class="muted">{{ f.description }}</div>
            </div>
          </div>
        </div>
        <template #footer>
          <el-button @click="configDialogVisible = false">取消</el-button>
          <el-button
            v-if="configFields.length"
            type="primary"
            :loading="configSaving"
            @click="savePluginConfig"
          >保存配置</el-button>
        </template>
      </el-dialog>

      <el-dialog
        v-model="importDialogVisible"
        title="新增导入记录"
        width="700px"
        @closed="stopImportPoll"
      >
        <div v-if="!importPreview && importCurrentId" class="import-progress">
          <el-progress
            :percentage="importProgress"
            :status="importError ? 'exception' : undefined"
            :stroke-width="10"
          />
          <p class="import-stage">{{ importStage || '处理中…' }}</p>
          <el-alert
            v-if="importError"
            type="error"
            :closable="false"
            :title="importError"
            description="可以重试；已完成的段落不会重复提取。"
          />
        </div>
        <div v-else-if="!importPreview" class="import-upload">
          <div class="config-row">
            <label>导入给</label>
            <div class="config-control">
              <el-select v-model="importQq" filterable placeholder="选择 QQ" style="width: 100%">
                <el-option
                  v-for="u in pluginUsers"
                  :key="u.qqId"
                  :label="`${u.name}（${u.qqId}）`"
                  :value="Number(u.qqId)"
                />
              </el-select>
            </div>
          </div>
          <div
            class="import-drop"
            @dragover.prevent
            @drop.prevent="onImportDrop"
          >
            <div v-if="importFile">{{ importFile.name }}</div>
            <div v-else class="muted">拖入或选择导出文件（JSON / Markdown / TXT / HTML / ZIP）</div>
            <input type="file" accept=".json,.md,.markdown,.txt,.html,.htm,.zip" @change="onImportFile" />
          </div>
          <p class="detail-note">
            只读取上传文件，不登录 DeepSeek。普通聊天不会强行生成人设。
          </p>
        </div>
        <div v-else class="import-preview">
          <el-descriptions :column="2" size="small" border>
            <el-descriptions-item label="类型">
              {{ importPreview.conversationType === 'roleplay' ? '角色扮演'
                : importPreview.conversationType === 'mixed' ? '混合' : '普通聊天' }}
            </el-descriptions-item>
            <el-descriptions-item label="人设">
              {{ importPreview.persona?.detected
                ? `${importPreview.persona.name || '未命名'}（${Math.round((importPreview.persona.confidence || 0) * 100)}%）`
                : '未检测到' }}
            </el-descriptions-item>
            <el-descriptions-item label="重要信息">{{ (importPreview.facts || []).length }} 条</el-descriptions-item>
            <el-descriptions-item label="沟通偏好">{{ (importPreview.styles || []).length }} 条</el-descriptions-item>
          </el-descriptions>

          <div v-if="importPreview.persona?.detected" class="import-block">
            <h5>人设预览</h5>
            <div v-for="(v, k) in (importPreview.persona.sections || {})" :key="k" class="import-section">
              <b>【{{ k }}】</b>
              <span>{{ v }}</span>
            </div>
            <el-checkbox v-model="importApplyPersona">应用这个人设</el-checkbox>
            <el-checkbox v-model="importEnablePersona">立即对 {{ importQq }} 开启</el-checkbox>
          </div>

          <div class="import-block">
            <h5>重要信息</h5>
            <el-checkbox v-model="importApplyFacts">写入记忆库</el-checkbox>
            <div class="import-facts">
              <el-checkbox
                v-for="(f, i) in (importPreview.facts || [])"
                :key="i"
                :model-value="importSelectedFacts.includes(i)"
                @change="toggleImportFact(i)"
              >
                <b>{{ f.key }}</b>：{{ f.value }}
                <span class="muted">（{{ f.category }}）</span>
              </el-checkbox>
            </div>
          </div>

          <el-alert
            v-if="importPreview.truncated"
            type="warning"
            :closable="false"
            title="记录过长，已截断后处理；建议拆分文件再导入。"
          />
          <el-alert
            v-if="(importPreview.warnings || []).length"
            type="warning"
            :closable="false"
            :title="(importPreview.warnings || []).join('；')"
          />
        </div>
        <template #footer>
          <el-button @click="importDialogVisible = false">取消</el-button>
          <el-button
            v-if="!importPreview && importCurrentId && importError"
            type="primary"
            @click="retryImport"
          >重试</el-button>
          <el-button
            v-else-if="!importPreview"
            type="primary"
            :loading="importLoading"
            @click="uploadImport"
          >上传并解析</el-button>
          <el-button v-else type="primary" :loading="importLoading" @click="applyImport">
            确认导入
          </el-button>
        </template>
      </el-dialog>

      <el-dialog v-model="recordVisible" title="记录详情" width="620px">
        <div class="record-content">{{ recordContent }}</div>
      </el-dialog>
      <el-dialog v-model="runVisible" title="生成结果" width="620px">
        <div class="record-content">{{ runText }}</div>
      </el-dialog>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, h, nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { UploadFilled } from '@element-plus/icons-vue'

interface InstalledRow {
  id: string
  name: string
  version: string
  runtime: string
  status: string
  description: string
  intent?: string
  enabledFor: number[]
}

interface PreviewInfo {
  id: string
  name: string
  version: string
  runtime: string
  intent?: string
  outbound: string[]
  memoryWrite: string
}

const loading = ref(false)
const installing = ref(false)
const pluginEnabled = ref(false)
const bots = ref<number[]>([])
const installed = ref<InstalledRow[]>([])
const runs = ref<any[]>([])
const preview = ref<PreviewInfo | null>(null)
const previewVisible = ref(false)
const pendingFile = ref<File | null>(null)

// ── 商店（文档 §7.3 / §7.5）──────────────────────────────────────
const tab = ref<'store' | 'installed' | 'runs'>('store')
const storeStatus = ref<{ enabled: boolean; url?: string; count?: number; needsPublicKey?: boolean; canPublish?: boolean; canReview?: boolean }>({ enabled: false })
const pending = ref<any[]>([])
const pendingLoading = ref(false)
const authorToken = ref(localStorage.getItem('authorToken:' + (storeStatus.value.url || '')) || '')
const authorApplication = ref<any>(null)
const authorApplyVisible = ref(false)
const authorTokenVisible = ref(false)
const authorApplying = ref(false)
const authorApplyForm = ref({ name: '', namespace: '', account: '', contact: '', reason: '' })
const authorMode = ref<'normal' | 'bundle'>('normal')
const authorPluginId = ref('')
const authorFile = ref<File | null>(null)
const authorInput = ref<HTMLInputElement | null>(null)
const authorUploading = ref(false)
const authorResult = ref<{ ok: boolean; text: string } | null>(null)
const authorPollTimer = ref<number | null>(null)
const applications = ref<any[]>([])
const applicationsLoading = ref(false)
const publishFile = ref<File | null>(null)
const publishInput = ref<HTMLInputElement | null>(null)
const publishing = ref(false)
const publishResult = ref<{ ok: boolean; text: string } | null>(null)
const storeAvailable = ref(true)
const storeReason = ref('')
const storePlugins = ref<any[]>([])
const healthChecking = ref(false)
const storeById = computed(() => new Map(storePlugins.value.map((p: any) => [p.id, p])))
const upgradableCount = computed(() => storePlugins.value.filter((p: any) => p.upgradable).length)
function storeUpgrade(row: any): any {
  const p = storeById.value.get(row.id)
  return p && p.upgradable ? p : null
}
const storeLoading = ref(false)
const storePreviewVisible = ref(false)
const storeAssetsBytes = computed(() =>
  (storePreview.value?.manifest?.service?.assets || []).reduce(
    (n: number, a: any) => n + (a.size || 0),
    0,
  ),
)
const storePreview = ref<any>(null)
const storeInstalling = ref(false)

function runtimeHint(m: any): string {
  switch (m?.runtime) {
    case 'local': return '需要本机运行一个 HTTP 服务；插件包本身不含模型和依赖。'
    case 'service': return '宿主会用 service-agent 自动启动容器、分配端口并写回地址；需要本机 Docker。'
    case 'hosted': return '使用作者部署的远端服务，本地无需额外环境。'
    case 'data': return '纯数据包，无需外部服务。'
    case 'prompt': return '由宿主调用模型，无需外部服务。'
    default: return '-'
  }
}

function fmtBytes(n?: number): string {
  if (!n) return '-'
  if (n < 1024) return n + ' B'
  if (n < 1024 * 1024) return (n / 1024).toFixed(1) + ' KB'
  return (n / 1024 / 1024).toFixed(2) + ' MB'
}

function onTabChange(name: string | number) {
  if (name === 'review') {
    loadPending()
    loadMinioStorage()
  }
}

function setPublishFile(file: File | null) {
  publishResult.value = null
  if (!file) {
    publishFile.value = null
    return
  }
  if (!file.name.toLowerCase().endsWith('.zip')) {
    publishFile.value = null
    ElMessage.error('只支持 .zip 插件包')
    return
  }
  publishFile.value = file
}

function onPublishFile(e: Event) {
  const input = e.target as HTMLInputElement
  setPublishFile(input.files?.[0] || null)
  input.value = ''
}

function onDropPublish(e: DragEvent) {
  setPublishFile(e.dataTransfer?.files?.[0] || null)
}

function openOwnerConsole() {
  const base = (storeStatus.value.url || '').replace(/\/$/, '')
  if (!base) { ElMessage.warning('还没有配置商店地址'); return }
  window.open(base + '/author/', '_blank')
}

function openOwnerAdmin() {
  const base = (storeStatus.value.url || '').replace(/\/$/, '')
  if (!base) { ElMessage.warning('还没有配置商店地址'); return }
  window.open(base + '/owner/', '_blank')
}

function clearPublish() {
  publishFile.value = null
  publishResult.value = null
}

async function doPublish() {
  if (!publishFile.value) return
  publishing.value = true
  publishResult.value = null
  try {
    const fd = new FormData()
    fd.append('file', publishFile.value)
    const r = await call<any>('/api/store/publish', { method: 'POST', body: fd })
    publishResult.value = {
      ok: true,
      text: `${r.pluginId} v${r.version} 已进入待审队列，所有者通过后会出现在商店。`,
    }
    publishFile.value = null
    ElMessage.success('已提交，等待审核')
  } catch (e: any) {
    publishResult.value = { ok: false, text: e.message || '上传失败' }
    ElMessage.error(publishResult.value.text)
  } finally {
    publishing.value = false
  }
}

const minioStorage = ref<any>(null)
const minioLoading = ref(false)
const assetRows = ref<any[]>([])
const assetsLoading = ref(false)
const assetUploadVisible = ref(false)
const assetPluginId = ref('nuanyu.cover')
const assetName = ref('')
const assetFile = ref<File | null>(null)
const assetUploading = ref(false)
const assetProgress = ref(0)
const assetResult = ref<any>(null)

async function loadMinioStorage() {
  minioLoading.value = true
  try {
    minioStorage.value = await call<any>('/api/store/admin/storage')
  } catch (e: any) {
    minioStorage.value = { ok: false, error: e.message }
  } finally {
    minioLoading.value = false
  }
  loadAssets()
}

function openAssetUpload() {
  assetUploadVisible.value = true
  assetFile.value = null
  assetName.value = ''
  assetProgress.value = 0
  assetResult.value = null
}

function onAssetFile(e: Event) {
  const f = (e.target as HTMLInputElement).files?.[0]
  assetFile.value = f || null
  if (f && !assetName.value) assetName.value = `models/${f.name}`
}

async function uploadAsset() {
  const file = assetFile.value
  const pluginId = assetPluginId.value.trim()
  const name = assetName.value.trim()
  if (!file || !pluginId || !name) {
    ElMessage.warning('插件 id、文件名、文件都要填')
    return
  }
  assetUploading.value = true
  assetProgress.value = 0
  assetResult.value = null
  try {
    const init = await call<any>(`/api/store/admin/assets/proxy/${encodeURIComponent(pluginId)}/multipart/init`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ name, size: file.size }),
    })
    if (!init.ok || !init.uploadId) {
      throw new Error(init.errors?.[0]?.message || init.message || '初始化上传失败')
    }
    const uploadId = init.uploadId
    const chunkSize = Number(init.chunkSize || 32 * 1024 * 1024)
    const total = Math.ceil(file.size / chunkSize)
    for (let i = 0; i < total; i++) {
      const part = file.slice(i * chunkSize, Math.min((i + 1) * chunkSize, file.size))
      const r = await fetch(
        `/api/store/admin/assets/proxy/${encodeURIComponent(pluginId)}/multipart/rawpart`
          + `?uploadId=${encodeURIComponent(uploadId)}&partNumber=${i + 1}`,
        {
          method: 'PUT',
          credentials: 'include',
          headers: { 'Content-Type': 'application/octet-stream' },
          body: part,
        },
      )
      if (!r.ok) {
        let msg = `分片 ${i + 1} 上传失败`
        try {
          const j = await r.json()
          msg = j.errors?.[0]?.message || msg
        } catch { /* ignore */ }
        throw new Error(msg)
      }
      assetProgress.value = Math.round(((i + 1) / total) * 95)
    }
    const done = await call<any>(`/api/store/admin/assets/proxy/${encodeURIComponent(pluginId)}/multipart/complete`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ uploadId }),
    })
    if (!done.ok) {
      throw new Error(done.errors?.[0]?.message || done.message || '合并失败')
    }
    assetProgress.value = 100
    assetResult.value = done
    ElMessage.success('资产上传完成')
    await loadAssets()
    await loadMinioStorage()
  } catch (e: any) {
    ElMessage.error(e.message || '上传失败')
  } finally {
    assetUploading.value = false
  }
}

async function loadAssets() {
  assetsLoading.value = true
  try {
    const r = await call<any>('/api/store/admin/assets')
    assetRows.value = r.items || []
  } catch (e: any) {
    assetRows.value = []
    ElMessage.error(e.message || '读取模型资产失败')
  } finally {
    assetsLoading.value = false
  }
}

async function deleteAsset(row: any) {
  try {
    await ElMessageBox.confirm(
      `删除资产「${row.name}」？引用它的 service 插件会下载失败。`,
      '删除模型资产',
      { type: 'warning', confirmButtonText: '删除', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    await call(`/api/store/admin/assets/${row.id}`, { method: 'DELETE' })
    ElMessage.success('已删除')
    await loadAssets()
    await loadMinioStorage()
  } catch (e: any) {
    ElMessage.error(e.message || '删除失败')
  }
}

function storeBase(): string {
  return (storeStatus.value.url || '').replace(/\/$/, '')
}
function authorAppKey(): string {
  return 'authorApplication:' + storeBase()
}
function saveAuthorToken() {
  if (!authorToken.value.trim()) return ElMessage.warning('先填作者 token')
  localStorage.setItem('authorToken:' + storeBase(), authorToken.value.trim())
  authorToken.value = authorToken.value.trim()
  ElMessage.success('作者 token 已保存')
}
function onAuthorFile(e: Event) {
  authorFile.value = (e.target as HTMLInputElement).files?.[0] || null
  ;(e.target as HTMLInputElement).value = ''
}
function openAuthorApply() {
  authorApplyForm.value = { name: '', namespace: '', account: '', contact: '', reason: '' }
  authorApplyVisible.value = true
}
async function submitAuthorApply() {
  const base = storeBase()
  if (!base) return ElMessage.warning('还没有配置商店地址')
  const f = authorApplyForm.value
  if (!f.name || !f.namespace || !f.account) return ElMessage.warning('名称、命名空间、账号都要填')
  authorApplying.value = true
  try {
    const r = await fetch(base + '/api/v1/author/apply', {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(f),
    }).then(async (x) => { const d = await x.json(); if (!x.ok) throw new Error((d.errors || []).map((e: any) => e.message).join('；')); return d })
    localStorage.setItem(authorAppKey(), JSON.stringify({ id: r.applicationId, key: r.lookupKey, namespace: f.namespace }))
    authorApplication.value = { id: r.applicationId, status: 'pending', namespace: f.namespace }
    authorApplyVisible.value = false
    ElMessage.success('申请已提交，A 审核通过后这里会自动出现 token')
    startAuthorPoll()
  } catch (e: any) { ElMessage.error(e.message || '申请失败') } finally { authorApplying.value = false }
}
function startAuthorPoll() {
  if (authorPollTimer.value) window.clearInterval(authorPollTimer.value)
  authorPollTimer.value = window.setInterval(checkAuthorApplication, 5000) as unknown as number
  checkAuthorApplication()
}
async function checkAuthorApplication() {
  const raw = localStorage.getItem(authorAppKey())
  if (!raw) return
  try {
    const a = JSON.parse(raw)
    const base = storeBase()
    const d = await fetch(`${base}/api/v1/author/application/${a.id}?key=${encodeURIComponent(a.key)}`).then((x) => x.json())
    if (!d.ok) return
    authorApplication.value = { id: a.id, status: d.status, namespace: d.namespace || a.namespace }
    if (d.authorToken) {
      authorToken.value = d.authorToken
      localStorage.setItem('authorToken:' + base, d.authorToken)
      localStorage.removeItem(authorAppKey())
      authorApplication.value = { ...authorApplication.value, status: 'approved' }
      ElMessage.success('A 已通过，作者 token 已自动填入')
      if (authorPollTimer.value) window.clearInterval(authorPollTimer.value)
    }
  } catch {}
}
async function authorUpload() {
  const base = storeBase()
  if (!base) return ElMessage.warning('还没有配置商店地址')
  if (!authorToken.value.trim()) return ElMessage.warning('先填作者 token，或点“申请 token”')
  if (!authorFile.value) return ElMessage.warning('先选择 zip')
  if (authorMode.value === 'bundle' && !authorPluginId.value.trim()) return ElMessage.warning('bundle 要填插件 id')
  authorUploading.value = true
  authorResult.value = null
  try {
    const fd = new FormData()
    fd.append('file', authorFile.value)
    const path = authorMode.value === 'bundle'
      ? `/api/v1/author/releases/${encodeURIComponent(authorPluginId.value.trim())}`
      : '/api/v1/author/upload'
    const res = await fetch(base + path, { method: 'POST', headers: { 'X-Author-Token': authorToken.value.trim() }, body: fd })
    const d = await res.json().catch(() => ({}))
    if (!res.ok) throw new Error((d.errors || []).map((e: any) => e.message).join('；') || `上传失败 ${res.status}`)
    authorResult.value = { ok: true, text: `已提交，进入 A 的待审队列：${d.pluginId || ''} ${d.version || ''}` }
    authorFile.value = null
  } catch (e: any) {
    authorResult.value = { ok: false, text: e.message || '上传失败' }
  } finally { authorUploading.value = false }
}
async function loadApplications() {
  if (!storeStatus.value.canReview) return
  applicationsLoading.value = true
  try {
    const r = await call<any>('/api/store/admin/author-applications')
    applications.value = r.applications || []
  } catch (e: any) { ElMessage.error(e.message || '读取作者申请失败') } finally { applicationsLoading.value = false }
}
async function reviewApplication(row: any, action: 'approve' | 'reject') {
  try {
    await ElMessageBox.confirm(`确定${action === 'approve' ? '通过' : '拒绝'} ${row.name}（${row.namespace}）的申请？`, '作者申请审核', { type: action === 'approve' ? 'success' : 'warning' })
    await call(`/api/store/admin/author-applications/${row.id}/review`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ action, note: '' }) })
    ElMessage.success(action === 'approve' ? '已通过，作者 token 会出现在 B 的上传页' : '已拒绝')
    loadApplications()
  } catch (e: any) { if (e !== 'cancel') ElMessage.error(e.message || '审核失败') }
}

async function loadPending() {
  if (!storeStatus.value.canReview) return
  pendingLoading.value = true
  try {
    const r = await call<any>('/api/store/admin/pending')
    pending.value = (r.items || []).map((x: any) => ({ ...x, id: x.submissionId ?? x.id }))
  } catch (e: any) {
    ElMessage.error(e.message || '读取待审列表失败')
  } finally {
    pendingLoading.value = false
  }
}

async function reviewItem(row: any, action: 'approve' | 'reject') {
  const label = action === 'approve' ? '通过' : '驳回'
  try {
    await ElMessageBox.confirm(`确定${label} ${row.pluginId} v${row.version}？`, '审核确认', {
      type: action === 'approve' ? 'success' : 'warning',
    })
    await call(`/api/store/admin/review/${row.submissionId}`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ action, note: '' }),
    })
    ElMessage.success(`已${label}`)
    loadPending()
    loadMinioStorage()
  } catch (e: any) {
    if (e !== 'cancel') ElMessage.error(e.message || `${label}失败`)
  }
}

async function loadStore(forceRefresh = false) {
  storeLoading.value = true
  try {
    if (forceRefresh) {
      await call('/api/store/refresh', { method: 'POST' }).catch(() => {})
    }
    const st = await call<any>('/api/store/status')
    storeStatus.value = st
    if (!st.enabled) {
      storeAvailable.value = false
      storeReason.value = ''
      storePlugins.value = []
      // 没配商店就退回「已安装」，别让人对着空 Tab 发愣
      tab.value = 'installed'
      return
    }
    if (st.canReview) loadPending()
    if (st.needsPublicKey) {
      storeAvailable.value = false
      storeReason.value = '商店公钥未配置'
      storePlugins.value = []
      return
    }
    const data = await call<any>('/api/store/plugins')
    storeAvailable.value = !!data.available
    storeReason.value = data.reason || ''
    storePlugins.value = data.plugins || []
  } catch (e: any) {
    storeAvailable.value = false
    storeReason.value = e.message || '商店暂不可用'
  } finally {
    storeLoading.value = false
  }
}

async function checkHealth() {
  healthChecking.value = true
  try {
    const res = await call<any>('/api/plugins/health-check', { method: 'POST' })
    ElMessage.success(`已检查 ${res.checked || 0} 个服务`)
    await load()
  } catch (e: any) {
    ElMessage.error(e.message || '检查失败')
  } finally {
    healthChecking.value = false
  }
}

async function openStorePreview(row: any) {
  storePreviewVisible.value = true
  storePreview.value = { pluginId: row.id, version: row.latest, ok: true, upgrading: !!row.upgradable }
  try {
    const preview = await call<any>('/api/store/preview', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ id: row.id, version: row.latest }),
    })
    storePreview.value = { ...preview, upgrading: !!row.upgradable, changelog: row.changelog || null }
  } catch (e: any) {
    storePreview.value = { pluginId: row.id, version: row.latest, ok: false, issues: [{ message: e.message }] }
  }
}

async function confirmStoreInstall() {
  const p = storePreview.value
  if (!p?.sha256) {
    ElMessage.error('预览信息不完整，请重新打开')
    return
  }
  storeInstalling.value = true
  try {
    const res = await call<any>('/api/store/install', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ id: p.pluginId, version: p.version, sha256: p.sha256 }),
    })
    if (res.ok) {
      storePreviewVisible.value = false
      ElMessage.success(res.hint || '已安装')
      await Promise.all([load(), loadStore()])
    } else {
      ElMessage.error(res.issues?.[0]?.message || '安装失败')
    }
  } catch (e: any) {
    ElMessage.error(e.message || '安装失败')
  } finally {
    storeInstalling.value = false
  }
}

// ── 插件详情（只读展示包内 manifest，不改状态）────────────────────
const detailVisible = ref(false)
const detailLoading = ref(false)
const detail = ref<any>(null)
const configSection = ref<HTMLElement | null>(null)
// 版本与回滚（§7.4）：当前版 + 备着的上一版
const versionsInfo = ref<any>(null)
const rollingBack = ref(false)
const versionRows = computed<any[]>(() => versionsInfo.value?.versions || [])
const canRollback = computed(() => versionRows.value.some((v: any) => v.previous))
const pluginPermissions = computed<any[]>(() => detail.value?.permissions || [])
const ackEntries = computed<any[]>(() => Object.entries(detail.value?.ackState || {}))

function fmtTime(ms?: number): string {
  if (!ms) return '-'
  const d = new Date(ms)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

async function rollback() {
  const id = detail.value?.id
  if (!id) return
  const prev = versionRows.value.find((v: any) => v.previous)
  try {
    await ElMessageBox.confirm(
      `把「${detail.value.manifest?.name || id}」回滚到 ${prev?.version}？\n`
      + `当前版本 ${detail.value.version} 会留作下一次回滚点；记忆不回滚。`,
      '确认回滚',
      { type: 'warning', confirmButtonText: '回滚', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  rollingBack.value = true
  try {
    const r = await call<any>(`/api/plugins/${encodeURIComponent(id)}/rollback`, { method: 'POST' })
    if (!r.ok) {
      ElMessage.error(r.message || '回滚失败')
      return
    }
    ElMessage.success(r.hint || r.message || '已回滚')
    await load()
    const row = installed.value.find((x) => x.id === id)
    if (row) await openDetail(row)
  } catch (e: any) {
    ElMessage.error(e.message || '回滚失败')
  } finally {
    rollingBack.value = false
  }
}

const detailTitle = computed(() =>
  detail.value ? `${detail.value.manifest?.name || detail.value.id} · 插件详情` : '插件详情',
)

// local 型：地址由部署者填，保存前必须先测通（文档 §7.6）
const serviceDataBytes = ref(0)
const serviceStatusLoading = ref(false)
const serviceLogVisible = ref(false)
const serviceLogLoading = ref(false)
const serviceLogText = ref('')
const purgeData = ref(false)
const scanVisible = ref(false)
const scanLoading = ref(false)
const scanResult = ref<any>(null)
const scanCleanLogs = computed(() => (scanResult.value?.logs || '').replace(/\x1b\[[0-9;]*m/g, ''))
const endpointInput = ref('')
const endpointTesting = ref(false)
const endpointSaving = ref(false)

async function refreshServiceStatus() {
  if (!detail.value?.id) return
  serviceStatusLoading.value = true
  try {
    const r = await call<any>(`/api/plugins/${encodeURIComponent(detail.value.id)}/service/status`)
    if (r.ok) serviceDataBytes.value = Number(r.dataBytes || 0)
  } catch {
    /* 状态接口失败不影响详情 */
  } finally {
    serviceStatusLoading.value = false
  }
}

async function openServiceLogs() {
  if (!detail.value?.id) return
  serviceLogVisible.value = true
  serviceLogLoading.value = true
  serviceLogText.value = ''
  try {
    const r = await call<any>(`/api/plugins/${encodeURIComponent(detail.value.id)}/service/logs`)
    serviceLogText.value = r.logs || r.message || '（没有日志）'
  } catch (e: any) {
    serviceLogText.value = e.message || '读取日志失败'
  } finally {
    serviceLogLoading.value = false
  }
}

async function restartService() {
  if (!detail.value?.id) return
  try {
    await ElMessageBox.confirm('重启这个插件容器？正在跑的任务会中断。', '重启容器', {
      type: 'warning',
      confirmButtonText: '重启',
      cancelButtonText: '取消',
    })
  } catch {
    return
  }
  try {
    const r = await call<any>(`/api/plugins/${encodeURIComponent(detail.value.id)}/service/restart`, {
      method: 'POST',
    })
    if (!r.ok) {
      ElMessage.error(r.message || '重启失败')
      return
    }
    ElMessage.success('已重启')
    await refreshServiceStatus()
  } catch (e: any) {
    ElMessage.error(e.message || '重启失败')
  }
}

async function scanService() {
  if (!detail.value?.id) return
  scanVisible.value = true
  scanLoading.value = true
  scanResult.value = null
  try {
    scanResult.value = await call<any>(`/api/plugins/${encodeURIComponent(detail.value.id)}/scan`, {
      method: 'POST',
    })
  } catch (e: any) {
    scanResult.value = { ok: false, exitCode: -1, image: '', logs: e.message }
  } finally {
    scanLoading.value = false
  }
}

async function testEndpoint() {
  if (!detail.value || !endpointInput.value.trim()) return
  endpointTesting.value = true
  try {
    const r = await call<any>(`/api/plugins/${encodeURIComponent(detail.value.id)}/endpoint/test`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: endpointInput.value.trim() }),
    })
    if (r.ok) ElMessage.success(`连接正常（${r.latencyMs}ms）`)
    else ElMessage.error(r.message || '连不上')
  } catch (e: any) {
    ElMessage.error(e.message || '测试失败')
  } finally {
    endpointTesting.value = false
  }
}

async function saveEndpoint() {
  if (!detail.value || !endpointInput.value.trim()) return
  endpointSaving.value = true
  try {
    const r = await call<any>(`/api/plugins/${encodeURIComponent(detail.value.id)}/endpoint`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ url: endpointInput.value.trim() }),
    })
    if (r.ok) {
      ElMessage.success(r.message || '已保存')
      await openDetail({ id: detail.value.id })
    } else {
      ElMessage.error(r.message || '保存失败')
    }
  } catch (e: any) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    endpointSaving.value = false
  }
}

const runtimeLabel = computed(() => {
  const m = detail.value?.manifest
  if (!m) return '-'
  const map: Record<string, string> = {
    data: '数据型（查表，素材在包里）',
    prompt: '提示词型（宿主代调模型）',
    hosted: '作者服务（远端 HTTP）',
    local: '本机服务（本机进程）',
    service: '托管容器（service-agent 自动）',
    process: '独立进程',
  }
  return map[m.runtime] || m.runtime
})

const connectionType = computed(() => {
  const m = detail.value?.manifest
  if (!m) return '-'
  if (m.runtime === 'data') return '无 —— 数据型，完全离线'
  if (m.runtime === 'prompt') return '无 —— 由宿主调用模型'
  if (m.runtime === 'hosted') return '作者部署的远端服务'
  if (m.runtime === 'local') return '本机进程（宿主转发）'
  if (m.runtime === 'service') return '本机 Docker 容器（自动启动/分配端口）'
  return m.runtime
})

const endpointRows = computed<{ label: string; value: string }[]>(() => {
  const d = detail.value
  const m = d?.manifest
  if (!m) return []
  const rows: { label: string; value: string }[] = []
  if (m.runtime === 'local') {
    // 实例上真实填过的地址优先，没填过才退回 manifest 里的示例地址
    rows.push({ label: '本地地址', value: d.endpoint || m.local?.endpointHint || '未配置' })
    if (m.local?.invoke) rows.push({ label: '调用路径', value: m.local.invoke })
    if (m.local?.health) rows.push({ label: '健康检查', value: m.local.health })
  }
  if (m.runtime === 'service') {
    rows.push({ label: '服务地址', value: d.endpoint || '启动中…' })
    if (m.service?.image) rows.push({ label: '镜像', value: m.service.image })
    const assets = m.service?.assets || []
    if (assets.length) {
      rows.push({
        label: '模型/资产',
        value: `${assets.length} 个 · ${fmtBytes(assets.reduce((n: number, a: any) => n + (a.size || 0), 0))}`,
      })
    }
    if (m.service?.invoke) rows.push({ label: '调用路径', value: m.service.invoke })
    if (m.service?.health) rows.push({ label: '健康检查', value: m.service.health })
  }
  if (m.runtime === 'hosted' && (d.endpoint || m.hosted?.endpoint)) {
    rows.push({ label: '服务地址', value: d.endpoint || m.hosted.endpoint })
    if (m.hosted?.health) rows.push({ label: '健康检查', value: m.hosted.health })
  }
  if (!rows.length && d.endpoint) rows.push({ label: '端点', value: d.endpoint })
  return rows
})

const outbound = computed<string[]>(() => detail.value?.manifest?.permissions?.network?.outbound || [])
const examples = computed<string[]>(() => detail.value?.manifest?.intent?.examples || [])
const actions = computed<any[]>(() => detail.value?.manifest?.actions || [])
const catalogEntries = computed<any[]>(() => detail.value?.manifest?.catalog?.entries || [])
const configFields = computed<any[]>(() => detail.value?.manifest?.config || [])
const configDialogVisible = ref(false)
const configLoading = ref(false)
const importSection = ref<HTMLElement | null>(null)
const configValues = ref<Record<string, any>>({})
const pluginUsers = ref<any[]>([])
const configSaving = ref(false)
const dataTables = ref<any[]>([])
const activeTable = ref('')
const tableRows = ref<any[]>([])
const tableColumns = ref<any[]>([])
const tableTotal = ref(0)
const recordVisible = ref(false)
const recordContent = ref('')
const schedules = ref<any[]>([])
const importRecords = ref<any[]>([])
const importDialogVisible = ref(false)
const importLoading = ref(false)
const importQq = ref<number | null>(null)
const importFile = ref<File | null>(null)
const importPreview = ref<any>(null)
const importCurrentId = ref(0)
const importProgress = ref(0)
const importStage = ref('')
const importError = ref('')
const importPollTimer = ref<number | null>(null)
const importApplyFacts = ref(true)
const importApplyPersona = ref(true)
const importEnablePersona = ref(true)
const importSelectedFacts = ref<number[]>([])
const runVisible = ref(false)
const runText = ref('')
const runningSchedule = ref(false)

const displayColumns = computed<any[]>(() =>
  tableColumns.value.filter((c: any) => c.name !== 'bot_id' && c.name !== 'id'))

async function openConfig(row: any) {
  configDialogVisible.value = true
  configLoading.value = true
  try {
    const id = encodeURIComponent(row.id)
    detail.value = await call<any>(`/api/plugins/${id}`)
    const r = await call<any>(`/api/plugins/${id}/config`)
    configValues.value = r.values || {}
    pluginUsers.value = await call<any[]>('/api/memories/graph/users')
    if (!configFields.value.length && (detail.value?.manifest?.imports || []).length) {
      configDialogVisible.value = false
      await openDetail(row)
      await nextTick()
      window.setTimeout(() => {
        importSection.value?.scrollIntoView({ block: 'start', behavior: 'smooth' })
      }, 150)
    }
  } catch (e: any) {
    configDialogVisible.value = false
    ElMessage.error(e.message || '读取配置失败')
  } finally {
    configLoading.value = false
  }
}

async function loadPluginExtras() {
  const id = detail.value?.id
  if (!id) return
  configValues.value = {}
  dataTables.value = []
  schedules.value = []
  const hasImports = (detail.value?.manifest?.imports || []).length > 0
  if (configFields.value.length || hasImports) {
    try {
      if (configFields.value.length) {
        const r = await call<any>(`/api/plugins/${encodeURIComponent(id)}/config`)
        configValues.value = r.values || {}
      }
      pluginUsers.value = await call<any[]>('/api/memories/graph/users')
    } catch { /* 配置读取失败不阻塞详情 */ }
  }
  try {
    const t = await call<any>(`/api/plugins/${encodeURIComponent(id)}/tables`)
    dataTables.value = t.storage?.tables || []
    if (dataTables.value.length) {
      activeTable.value = dataTables.value[0].name
      await loadRows()
    }
  } catch { /* 没有声明表也正常 */ }
  try {
    const s = await call<any>(`/api/plugins/${encodeURIComponent(id)}/schedules`)
    schedules.value = s.items || []
  } catch { /* 没有定时也正常 */ }
  if (hasImports) {
    await loadImports()
  }
}

async function loadImports() {
  const id = detail.value?.id
  if (!id) return
  try {
    const r = await call<any>(`/api/plugins/${encodeURIComponent(id)}/imports`)
    importRecords.value = r.items || []
  } catch { importRecords.value = [] }
}

function stopImportPoll() {
  if (importPollTimer.value != null) {
    window.clearTimeout(importPollTimer.value)
    importPollTimer.value = null
  }
}

function openImportDialog() {
  stopImportPoll()
  const targets = configValues.value.targetUsers
  const first = Array.isArray(targets) && targets.length ? Number(targets[0]) : 0
  importQq.value = first || (pluginUsers.value.length ? Number(pluginUsers.value[0].qqId) : null)
  importFile.value = null
  importPreview.value = null
  importCurrentId.value = 0
  importProgress.value = 0
  importStage.value = ''
  importError.value = ''
  importApplyFacts.value = true
  importApplyPersona.value = true
  importEnablePersona.value = true
  importSelectedFacts.value = []
  importDialogVisible.value = true
}

function onImportFile(e: Event) {
  const input = e.target as HTMLInputElement
  importFile.value = input.files?.[0] || null
  input.value = ''
}

function onImportDrop(e: DragEvent) {
  importFile.value = e.dataTransfer?.files?.[0] || null
}

async function uploadImport() {
  const id = detail.value?.id
  if (!id || !importQq.value || !importFile.value) {
    ElMessage.warning('先选 QQ 和文件')
    return
  }
  importLoading.value = true
  try {
    const fd = new FormData()
    fd.append('file', importFile.value)
    const r = await call<any>(
      `/api/plugins/${encodeURIComponent(id)}/imports?qqId=${importQq.value}`,
      { method: 'POST', body: fd })
    if (!r.ok) throw new Error(r.message || '上传失败')
    importCurrentId.value = r.result.importId
    importPreview.value = null
    importProgress.value = r.result.progress || 0
    importStage.value = r.result.status === 'queued' ? '排队中' : '处理中'
    importError.value = ''
    ElMessage.success('已上传，后台提取中')
    pollImport()
  } catch (e: any) {
    ElMessage.error(e.message || '上传失败')
  } finally {
    importLoading.value = false
  }
}

async function pollImport() {
  stopImportPoll()
  const id = detail.value?.id
  const importId = importCurrentId.value
  if (!id || !importId) return
  try {
    const r = await call<any>(
      `/api/plugins/${encodeURIComponent(id)}/imports/${importId}`)
    if (!r.ok) throw new Error(r.message || '读取进度失败')
    const item = r.item || {}
    importProgress.value = item.progress || 0
    importStage.value = item.stage || ''
    if (item.status === 'review' || item.status === 'applied') {
      const preview = { ...(item.preview || {}) }
      preview.truncated = !!item.truncated
      importPreview.value = preview
      importSelectedFacts.value = (preview.facts || []).map((_: any, i: number) => i)
      importApplyPersona.value = !!preview.persona?.detected
      importEnablePersona.value = !!preview.persona?.detected
      importLoading.value = false
      return
    }
    if (item.status === 'failed') {
      importError.value = item.error || '提取失败'
      importLoading.value = false
      return
    }
    importPollTimer.value = window.setTimeout(pollImport, 1500)
  } catch (e: any) {
    importError.value = e.message || '读取进度失败'
    importPollTimer.value = window.setTimeout(pollImport, 2500)
  }
}

async function retryImport() {
  const id = detail.value?.id
  if (!id || !importCurrentId.value) return
  importError.value = ''
  importProgress.value = 0
  importStage.value = '排队中'
  try {
    const r = await call<any>(
      `/api/plugins/${encodeURIComponent(id)}/imports/${importCurrentId.value}/retry`,
      { method: 'POST' })
    if (!r.ok) throw new Error(r.message || '重试失败')
    ElMessage.success('已重新排队')
    pollImport()
  } catch (e: any) {
    importError.value = e.message || '重试失败'
  }
}

function toggleImportFact(i: number) {
  const set = new Set(importSelectedFacts.value)
  if (set.has(i)) set.delete(i)
  else set.add(i)
  importSelectedFacts.value = Array.from(set)
}

async function applyImport() {
  const id = detail.value?.id
  if (!id || !importCurrentId.value) return
  importLoading.value = true
  try {
    const personaDetected = !!importPreview.value?.persona?.detected
    const r = await call<any>(
      `/api/plugins/${encodeURIComponent(id)}/imports/${importCurrentId.value}/apply`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          applyFacts: importApplyFacts.value,
          applyPersona: importApplyPersona.value && personaDetected,
          enablePersona: importEnablePersona.value && personaDetected,
          factIndexes: importSelectedFacts.value,
        }),
      })
    if (!r.ok) throw new Error(r.message || '应用失败')
    ElMessage.success('已写入')
    stopImportPoll()
    importDialogVisible.value = false
    await loadImports()
  } catch (e: any) {
    ElMessage.error(e.message || '应用失败')
  } finally {
    importLoading.value = false
  }
}

async function toggleImport(row: any) {
  const id = detail.value?.id
  if (!id) return
  try {
    const r = await call<any>(
      `/api/plugins/${encodeURIComponent(id)}/imports/${row.id}/enable?enabled=${!row.enabled}`,
      { method: 'POST' })
    if (!r.ok) throw new Error(r.message || '操作失败')
    ElMessage.success(row.enabled ? '已关闭' : '已开启')
    await loadImports()
  } catch (e: any) {
    ElMessage.error(e.message || '操作失败')
  }
}

async function loadRows() {
  const id = detail.value?.id
  if (!id || !activeTable.value) return
  const r = await call<any>(
    `/api/plugins/${encodeURIComponent(id)}/tables/${activeTable.value}/rows?page=1&size=20`)
  tableRows.value = r.items || []
  tableColumns.value = r.columns || []
  tableTotal.value = r.total || 0
}

async function savePluginConfig() {
  const id = detail.value?.id
  if (!id) return
  configSaving.value = true
  try {
    await call<any>(`/api/plugins/${encodeURIComponent(id)}/config`, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(configValues.value),
    })
    ElMessage.success('配置已保存')
    configDialogVisible.value = false
  } catch (e: any) {
    ElMessage.error(e.message || '保存失败')
  } finally {
    configSaving.value = false
  }
}

function cell(row: any, col: any): string {
  const value = row[col.name]
  if (value === null || value === undefined) return '-'
  if (col.name === 'user_id') {
    const u = pluginUsers.value.find((x: any) => String(x.qqId) === String(value))
    return u ? `${u.name}（${value}）` : String(value)
  }
  const text = String(value)
  return col.ui === 'longtext' && text.length > 60 ? text.slice(0, 60) + '…' : text
}

function importUserName(qq: any): string {
  const u = pluginUsers.value.find((x: any) => String(x.qqId) === String(qq))
  return u ? `${u.name}（${qq}）` : String(qq)
}

function importStatusText(status: string): string {
  const map: Record<string, string> = {
    parsing: '解析中', queued: '排队中', extracting: '提取中', review: '待确认', applied: '已应用', failed: '失败',
  }
  return map[status] || status || '-'
}

function openRecord(row: any) {
  recordContent.value = row.content || JSON.stringify(row, null, 2)
  recordVisible.value = true
}

async function runSchedule(s: any, dryRun: boolean) {
  const id = detail.value?.id
  if (!id) return
  runningSchedule.value = true
  try {
    const targets = configValues.value.targetUsers
    const target = Array.isArray(targets) && targets.length ? targets[0] : 0
    const r = await call<any>(
      `/api/plugins/${encodeURIComponent(id)}/schedules/${s.scheduleId}/run`
      + `?qqId=${target}&dryRun=${dryRun}&save=${!dryRun}`,
      { method: 'POST' })
    runText.value = r.result?.text || JSON.stringify(r)
    runVisible.value = true
    if (!dryRun) ElMessage.success('已发送')
  } catch (e: any) {
    ElMessage.error(e.message || '生成失败')
  } finally {
    runningSchedule.value = false
  }
}

/** 包内素材：catalog 里带 file 的条目，直接对应安装目录里的真实文件 */
const assetsRows = computed<any[]>(() =>
  (detail.value?.manifest?.catalog?.entries || [])
    .filter((e: any) => e && e.file)
    .map((e: any) => ({ name: e.value, file: e.file, durationMs: e.durationMs })),
)


const voiceText = computed(() => {
  const s = detail.value?.manifest?.voice?.strategy
  if (!s) return '不发语音'
  if (s === 'audio') return '包里自带音频'
  if (s === 'tts') return '宿主 TTS 合成'
  return s
})

const memoryWriteText = computed(() => {
  const mem = detail.value?.manifest?.memory
  if (!mem || !mem.policy || mem.policy === 'none') return '不写'
  return `${mem.policy} · ${mem.keyTemplate || ''}`
})

const enabledText = computed(() => {
  const e = detail.value?.enabledFor || {}
  const ids = Object.keys(e).filter((k) => e[k])
  return ids.length ? `账号 ${ids.join('、')}` : '未启用'
})

function paramsOf(a: any): any[] {
  if (!a?.params) return []
  return Object.entries(a.params as Record<string, any>).map(([name, v]) => ({ name, ...(v as any) }))
}

function fmtDefault(row: any): string {
  const v = row?.default
  if (v === null || v === undefined || v === '') return '—'
  return typeof v === 'boolean' ? (v ? '开' : '关') : String(v)
}

async function openDetail(row: any, focusConfig = false) {
  detailVisible.value = true
  detailLoading.value = true
  detail.value = null
  versionsInfo.value = null
  try {
    detail.value = await call<any>(`/api/plugins/${encodeURIComponent(row.id)}`)
    serviceDataBytes.value = 0
    purgeData.value = false
    if (detail.value?.manifest?.runtime === 'service') {
      refreshServiceStatus().catch(() => {})
    }
    await loadPluginExtras()
    endpointInput.value =
      detail.value?.endpoint || detail.value?.manifest?.local?.endpointHint || ''
    // 版本信息单独一个接口：详情页要能立刻判断「能不能回滚」
    versionsInfo.value = await call<any>(
      `/api/plugins/${encodeURIComponent(row.id)}/versions`,
    ).catch(() => null)
    if (focusConfig) {
      await nextTick()
      // 抽屉内容有渲染延迟，等一帧再滚
      window.setTimeout(() => {
        configSection.value?.scrollIntoView({ block: 'start', behavior: 'smooth' })
      }, 120)
    }
  } catch (e: any) {
    ElMessage.error(e.message || '读取详情失败')
    detailVisible.value = false
  } finally {
    detailLoading.value = false
  }
}

// 插件接口统一走真实后端（不进 mock 层，避免开发态被假数据挡住）
async function call<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers: Record<string, string> = {
    'X-QQ-Id': localStorage.getItem('activeQq') || '',
    ...(init.headers as Record<string, string> || {}),
  }
  const activeBot = localStorage.getItem('activeBotId')
  if (activeBot) headers['X-Bot-Id'] = activeBot
  const res = await fetch(path, {
    credentials: 'include',
    cache: 'no-store',
    ...init,
    headers,
  })
  if (!res.ok) {
    let msg = `请求失败 ${res.status}`
    try {
      const body = await res.json()
      if (body?.message) msg = body.message
    } catch {
      // 非 JSON 响应（比如网关 502），保留状态码
    }
    throw new Error(msg)
  }
  return (await res.json()) as T
}

async function load() {
  loading.value = true
  try {
    const data = await call<{ pluginEnabled: boolean; bots: number[]; installed: InstalledRow[] }>('/api/plugins')
    pluginEnabled.value = data.pluginEnabled
    bots.value = data.bots || []
    installed.value = data.installed || []
    runs.value = await call<any[]>('/api/plugins/runs?limit=50').catch(() => [])
  } catch (e: any) {
    ElMessage.error(e.message || '加载失败')
  } finally {
    loading.value = false
  }
}

async function onPickFile(options: any) {
  const file: File = options.file
  const form = new FormData()
  form.append('file', file)
  installing.value = true
  try {
    const res = await call<any>('/api/plugins/inspect', { method: 'POST', body: form })
    if (!res.ok) {
      ElMessage.error(res.issues?.[0]?.message || '体检未通过')
      return
    }
    preview.value = res.manifest
    pendingFile.value = file
    previewVisible.value = true
  } catch (e: any) {
    ElMessage.error(e.message || '检查失败')
  } finally {
    installing.value = false
  }
}

async function confirmInstall() {
  if (!pendingFile.value) return
  const form = new FormData()
  form.append('file', pendingFile.value)
  installing.value = true
  try {
    const res = await call<any>('/api/plugins/install', { method: 'POST', body: form })
    if (res.ok) {
      ElMessage.success('已安装，去打开开关吧')
      previewVisible.value = false
      pendingFile.value = null
      await load()
    } else {
      ElMessage.error(res.issues?.[0]?.message || '安装失败')
    }
  } catch (e: any) {
    ElMessage.error(e.message || '安装失败')
  } finally {
    installing.value = false
  }
}

/**
 * 启用前的权限确认（§7.7）。
 *
 * <p>后端只回「清单 + 摘要」，用户在弹窗里看到的是具体域名、条数，
 * 点确认后才带 digest 回来写库；取消则保持关闭。
 */
async function confirmPermissions(row: any, res: any): Promise<boolean> {
  const perms: any[] = res.permissions || []
  const children: any[] = [
    h('p', { style: 'margin:0 0 10px;color:#606266;line-height:1.6' },
      perms.length
        ? `「${row.name}」要用到下面这些能力，确认后才会启用：`
        : `确认启用「${row.name}」？`),
  ]
  for (const p of perms) {
    children.push(h('div', {
      style: 'padding:8px 10px;margin-bottom:8px;border-left:3px solid #e6a23c;'
        + 'background:#fdf6ec;border-radius:4px',
    }, [
      h('div', { style: 'font-weight:600;margin-bottom:2px;color:#303133' }, p.label || p.key),
      h('div', { style: 'color:#606266;font-size:12px;line-height:1.6' }, p.detail || ''),
    ]))
  }
  children.push(h('p', { style: 'margin:10px 0 0;color:#909399;font-size:12px;line-height:1.6' },
    '宿主只按上面写的范围放行：插件拿不到 QQ 号、群号和聊天记录。'
    + '升级后如果权限有变化，会再次要求你确认。'))
  try {
    await ElMessageBox.confirm(h('div', null, children), '启用前确认', {
      confirmButtonText: '我了解，启用',
      cancelButtonText: '取消',
      type: 'warning',
    })
    return true
  } catch {
    return false
  }
}

async function toggle(row: any, botId: number, value: boolean) {
  const base = `/api/plugins/${encodeURIComponent(row.id)}`
  try {
    if (value) {
      let res: any = await call<any>(`${base}/enable?botId=${botId}`, { method: 'POST' })
      if (res?.privacyBlocked) {
        ElMessage.warning(res.message || '隐私模式下不允许启用这个插件')
        await load()
        return
      }
      if (res?.needConfirm) {
        const ok = await confirmPermissions(row, res)
        if (!ok) {
          await load()
          return
        }
        res = await call<any>(
          `${base}/enable?botId=${botId}&ack=${encodeURIComponent(res.digest)}`,
          { method: 'POST' },
        )
        if (!res?.ok) {
          ElMessage.error(res?.message || '启用失败')
          await load()
          return
        }
      }
      if (!row.enabledFor.includes(botId)) row.enabledFor.push(botId)
      ElMessage.success('已启用')
    } else {
      await call(`${base}/disable?botId=${botId}`, { method: 'POST' })
      row.enabledFor = row.enabledFor.filter((id: number) => id !== botId)
      ElMessage.success('已停用')
    }
    if (detailVisible.value && detail.value?.id === row.id) await openDetail(row)
  } catch (e: any) {
    ElMessage.error(e.message || '操作失败')
    await load()
  }
}

async function uninstall(row: any) {
  try {
    const purge = detail.value?.id === row.id && purgeData.value
    await ElMessageBox.confirm(
      `卸载「${row.name}」会从所有账号停用它，并归档它写过的记忆（不删聊天记录）。`
        + (purge ? '\n同时会删除这个插件的服务数据（模型/上传歌曲），不可恢复。' : ''),
      '确认卸载',
      { type: 'warning', confirmButtonText: '卸载', cancelButtonText: '取消' },
    )
  } catch {
    return
  }
  try {
    const purge = detail.value?.id === row.id && purgeData.value
    await call(`/api/plugins/${encodeURIComponent(row.id)}${purge ? '?purgeData=true' : ''}`, {
      method: 'DELETE',
    })
    ElMessage.success('已卸载')
    await load()
  } catch (e: any) {
    ElMessage.error(e.message || '卸载失败')
  }
}

onMounted(() => {
  load()
  loadStore()
})
</script>

<style scoped>
.plugins-page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}
.plugin-tabs :deep(.el-tabs__header) {
  margin-bottom: 14px;
}
.card {
  padding: 18px 20px;
}
.hero {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}
.hero-main {
  display: flex;
  gap: 14px;
  align-items: flex-start;
}
.hero-icon {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-fill-color-light);
}
.hero-title {
  margin: 0 0 4px;
  font-size: 18px;
}
.hero-desc {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  max-width: 620px;
}
.card-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.card-head h3 {
  margin: 0;
  font-size: 15px;
}
.head-actions {
  display: flex;
  gap: 8px;
  align-items: center;
}
.plugin-name {
  display: flex;
  align-items: center;
  gap: 8px;
}
.plugin-desc {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  margin-top: 2px;
}
.intent {
  font-size: 12px;
  color: var(--el-text-color-regular);
}
.bot-switches {
  display: flex;
  gap: 14px;
  flex-wrap: wrap;
}
.bot-switch {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.bot-id {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.muted {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.config-line { margin-bottom: 6px; line-height: 1.6; }
.config-line code { margin: 0 6px; }

.scan-log { max-height: 420px; overflow: auto; padding: 10px; background: #0f1720; color: #d1fae5;
  border-radius: 8px; font-size: 11px; line-height: 1.5; white-space: pre-wrap; }

.preview-note {
  margin: 12px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.plugin-link {
  font-size: 14px;
  font-weight: 600;
  padding: 0;
}
.detail-body {
  padding-bottom: 24px;
}
.detail-section {
  margin-bottom: 22px;
}
.detail-section h4 {
  margin: 0 0 8px;
  font-size: 13px;
  font-weight: 600;
  color: var(--el-text-color-regular);
}
/* 权限清单：左侧色条表示风险等级，用户扫一眼就知道哪条最该在意 */
.perm-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.perm-item {
  padding: 8px 10px;
  border-left: 3px solid var(--el-color-info);
  background: var(--el-fill-color-lighter);
  border-radius: 4px;
}
.perm-item.lv-medium {
  border-left-color: var(--el-color-warning);
}
.perm-item.lv-high {
  border-left-color: var(--el-color-danger);
}
.perm-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
}
.perm-detail {
  margin-top: 2px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.ack-table {
  margin-top: 10px;
}
.version-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
}
.version-actions .muted {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.sub-head {
  margin: 16px 0 8px;
  font-size: 12px;
  font-weight: 500;
  color: var(--el-text-color-secondary);
}
.endpoint-editor {
  margin-top: 10px;
}
.endpoint-row {
  display: flex;
  gap: 8px;
  align-items: center;
}
.detail-note {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-secondary);
}
.addr {
  font-size: 12px;
  word-break: break-all;
}
.example-chips {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 6px;
}
.action-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 10px;
}
.action-item {
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--el-fill-color-lighter);
}
.action-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.action-desc {
  margin-top: 4px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.action-params {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}

.publish-card {
  padding: 22px 24px 24px;
}
.publish-head {
  align-items: flex-start;
}
.publish-title {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}
.publish-icon {
  width: 42px;
  height: 42px;
  flex: 0 0 42px;
  border-radius: 12px;
  display: grid;
  place-items: center;
  color: #fff;
  font-size: 20px;
  background: linear-gradient(135deg, #6c8cf5, #4f6ef0);
  box-shadow: 0 6px 16px rgba(79, 110, 240, .22);
}
.publish-title h3 {
  margin: 0;
}
.publish-title p {
  margin: 4px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.publish-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(240px, .8fr);
  gap: 22px;
  margin-top: 20px;
}
.publish-drop {
  border: 1.5px dashed #c9d4ea;
  border-radius: 14px;
  background: #f8faff;
  padding: 26px 20px;
  text-align: center;
  cursor: pointer;
  transition: border-color .18s ease, background .18s ease, transform .18s ease;
}
.publish-drop:hover {
  border-color: #6c8cf5;
  background: #f2f6ff;
}
.publish-drop.has-file {
  border-style: solid;
  border-color: #9fb3ee;
  background: #f5f8ff;
}
.drop-icon {
  width: 38px;
  height: 38px;
  margin: 0 auto 10px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  background: #e8efff;
  color: #4f6ef0;
  font-size: 20px;
}
.publish-drop strong {
  display: block;
  font-size: 14px;
  color: var(--el-text-color-primary);
}
.publish-drop p {
  margin: 5px 0 0;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.publish-file {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  background: #fff;
}
.file-badge {
  flex: 0 0 auto;
  padding: 3px 6px;
  border-radius: 6px;
  background: #eef3ff;
  color: #4f6ef0;
  font-size: 10px;
  font-weight: 700;
  letter-spacing: .04em;
}
.file-info {
  min-width: 0;
  flex: 1;
}
.file-name {
  overflow: hidden;
  white-space: nowrap;
  text-overflow: ellipsis;
  font-size: 13px;
}
.file-meta {
  margin-top: 2px;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}
.publish-actions {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 14px;
}
.publish-hint {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}
.publish-result {
  margin-top: 14px;
}
.publish-side {
  border-left: 1px solid var(--el-border-color-lighter);
  padding-left: 22px;
}
.publish-side h4 {
  margin: 2px 0 10px;
  font-size: 13px;
}
.publish-checklist {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  gap: 7px;
}
.publish-checklist li {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
}
.publish-checklist li span {
  color: #67c23a;
  font-weight: 700;
}
.publish-checklist code {
  font-size: 11px;
}
.publish-flow {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 18px;
  padding: 10px;
  border-radius: 10px;
  background: #fafbfe;
  border: 1px solid var(--el-border-color-lighter);
  font-size: 11px;
  color: var(--el-text-color-regular);
}
.publish-flow i {
  color: #b6c2d8;
  font-style: normal;
}
.publish-doc {
  display: inline-block;
  margin-top: 12px;
  color: #4f6ef0;
  font-size: 12px;
  text-decoration: none;
}
.publish-doc:hover {
  text-decoration: underline;
}
@media (max-width: 760px) {
  .publish-grid {
    grid-template-columns: 1fr;
  }
  .publish-side {
    border-left: none;
    border-top: 1px solid var(--el-border-color-lighter);
    padding-left: 0;
    padding-top: 16px;
  }
}

.changelog {
  white-space: pre-wrap;
  max-height: 160px;
  overflow: auto;
  margin: 0;
  font-family: Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.5;
}
.plugin-config-form { margin-top: 12px; display: flex; flex-direction: column; gap: 10px; }
.config-row { display: flex; gap: 12px; align-items: flex-start; }
.config-row > label { width: 96px; flex: none; color: var(--el-text-color-regular); font-size: 13px; padding-top: 6px; }
.config-control { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.schedule-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; padding: 8px 0; border-bottom: 1px dashed var(--el-border-color-light); }
.record-content { white-space: pre-wrap; line-height: 1.7; max-height: 55vh; overflow: auto; }
.import-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 8px; }
.import-upload { display: flex; flex-direction: column; gap: 12px; }
.import-drop { border: 1px dashed var(--el-border-color); border-radius: 8px; padding: 20px; text-align: center; display: flex; flex-direction: column; gap: 8px; align-items: center; }
.import-progress { padding: 24px 8px; display: flex; flex-direction: column; gap: 10px; }
.import-stage { margin: 0; color: var(--el-text-color-secondary); font-size: 13px; }
.import-preview { display: flex; flex-direction: column; gap: 12px; max-height: 60vh; overflow: auto; }
.import-block h5 { margin: 8px 0; }
.import-section { font-size: 13px; line-height: 1.6; margin-bottom: 4px; }
.import-facts { display: flex; flex-direction: column; gap: 4px; max-height: 220px; overflow: auto; margin-top: 4px; }

.author-publish { margin-top: 18px; padding: 18px; border: 1px solid var(--el-border-color-lighter); border-radius: 14px; background: linear-gradient(135deg, var(--el-fill-color-lighter), var(--el-bg-color)); }
.author-publish-head { display: flex; align-items: center; justify-content: space-between; gap: 14px; margin-bottom: 14px; }
.author-title { display: flex; align-items: center; gap: 12px; }
.author-step { width: 30px; height: 30px; border-radius: 9px; background: var(--el-color-primary); color: #fff; display: grid; place-items: center; font-weight: 700; box-shadow: 0 4px 12px rgb(64 158 255 / 22%); }
.author-title h4 { margin: 0; font-size: 15px; }
.author-title p { margin: 3px 0 0; color: var(--el-text-color-secondary); font-size: 12px; }
.author-grid { display: grid; grid-template-columns: minmax(0, .95fr) minmax(0, 1.25fr); gap: 12px; }
.author-card { background: var(--el-bg-color); border: 1px solid var(--el-border-color-lighter); border-radius: 10px; padding: 14px; display: flex; flex-direction: column; gap: 10px; }
.author-card-title { font-size: 13px; font-weight: 600; color: var(--el-text-color-primary); }
.author-token-line { display: flex; gap: 8px; }
.author-token-line :deep(.el-input) { flex: 1; }
.author-help { font-size: 12px; color: var(--el-text-color-secondary); }
.author-app-state { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.author-mode-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.author-mode-row :deep(.el-input) { width: 220px; }
.author-file-row { display: flex; align-items: center; gap: 10px; min-width: 0; }
.author-file-name { flex: 1; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; color: var(--el-text-color-secondary); font-size: 12px; }
.owner-publish { margin-top: 22px; padding-top: 18px; border-top: 1px dashed var(--el-border-color); }
.owner-publish-label { font-size: 13px; font-weight: 600; color: var(--el-text-color-regular); margin-bottom: 4px; }
@media (max-width: 900px) { .author-grid { grid-template-columns: 1fr; } }

</style>
