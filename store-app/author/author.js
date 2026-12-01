const $ = (s, el = document) => el.querySelector(s)
let token = localStorage.getItem('storeOwnerToken') || ''
const gate = $('#gate'), bench = $('#bench')

function show() {
  gate.hidden = !!token
  bench.hidden = !token
  if (token) loadPlugins()
}

async function api(path, init = {}) {
  const res = await fetch(path, {
    ...init,
    headers: { 'X-Admin-Token': token, ...(init.headers || {}) },
  })
  const data = await res.json().catch(() => ({}))
  if (!res.ok) throw new Error((data.errors || []).map((e) => `${e.field}: ${e.message}`).join('；') || `请求失败 ${res.status}`)
  return data
}

$('#doLogin').onclick = async () => {
  token = $('#loginToken').value.trim()
  if (!token) return alert('填 admin token')
  try {
    await api('/api/v1/admin/plugins')
    localStorage.setItem('storeOwnerToken', token)
    show()
  } catch (e) {
    token = ''
    alert(e.message)
  }
}
$('#logout').onclick = () => { token = ''; localStorage.removeItem('storeOwnerToken'); show() }

$('#doBundle').onclick = async () => {
  const id = $('#bundlePluginId').value.trim()
  const f = $('#bundleFile').files[0]
  const box = $('#bundleResult')
  if (!id || !f) return alert('填插件 id 并选择 bundle zip')
  box.hidden = false; box.className = 'upload-result'; box.textContent = '上传中…（大包可能要几分钟）'
  $('#doBundle').disabled = true
  try {
    const fd = new FormData(); fd.append('file', f)
    const data = await api(`/api/v1/admin/releases/${encodeURIComponent(id)}`, { method: 'POST', body: fd })
    box.classList.add('ok')
    box.textContent = `已解析：${data.pluginId} ${data.version}，submission #${data.submissionId}，进入待审队列；bundle #${data.assetId}`
    $('#bundleFile').value = ''
    loadPlugins()
  } catch (e) {
    box.classList.add('bad'); box.textContent = '失败：' + e.message
  } finally { $('#doBundle').disabled = false }
}

const STATUS = { approved: '已上架', unlisted: '已下架', pending: '待审核', yanked: '已撤回', blocked: '已拉黑' }

async function loadPlugins() {
  const mine = $('#mine')
  try {
    const data = await api('/api/v1/admin/plugins')
    mine.innerHTML = ''
    if (!data.plugins.length) { mine.innerHTML = '<p class="empty">还没有插件</p>'; return }
    for (const p of data.plugins) {
      const card = document.createElement('article'); card.className = 'card'
      const head = document.createElement('div'); head.className = 'card-head'
      head.innerHTML = `<div><h2 class="title">${p.name}（${p.id}）</h2><p class="meta">最新 ${p.latest || '-'} · 下载 ${p.downloads || 0}</p></div>`
      const st = document.createElement('span'); st.className = 'status'; st.textContent = STATUS[p.status] || p.status; st.dataset.status = p.status
      head.appendChild(st)
      const btn = document.createElement('button'); btn.className = 'btn ghost small'
      const listed = p.status === 'approved'
      btn.textContent = listed ? '下架' : '上架'
      btn.onclick = async () => {
        if (!confirm(`${listed ? '下架' : '上架'} ${p.id}？\n\n已安装实例不受影响。`)) return
        try { await api(`/api/v1/admin/plugins/${encodeURIComponent(p.id)}/visibility`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ listed: !listed }) }); loadPlugins() } catch (e) { alert(e.message) }
      }
      head.appendChild(btn)
      card.appendChild(head)
      mine.appendChild(card)
    }
  } catch (e) { mine.innerHTML = `<p class="empty">${e.message}</p>` }
}
show()
