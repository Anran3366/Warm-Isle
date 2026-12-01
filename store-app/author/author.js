const $ = (s, el = document) => el.querySelector(s)
let token = localStorage.getItem('storeAuthorToken') || ''
const gate = $('#gate'), bench = $('#bench'), panes = ['apply', 'register', 'login']
function pane(name) {
  for (const p of panes) { $('#tab' + p[0].toUpperCase() + p.slice(1)).classList.toggle('active', p === name); $('#' + p + 'Pane').hidden = p !== name }
}
$('#tabApply').onclick = () => pane('apply')
$('#tabRegister').onclick = () => pane('register')
$('#tabLogin').onclick = () => pane('login')
async function api(path, init = {}) {
  const res = await fetch(path, { ...init, headers: { 'X-Author-Token': token, ...(init.headers || {}) } })
  const data = await res.json().catch(() => ({}))
  if (!res.ok) throw new Error((data.errors || []).map((e) => `${e.field}: ${e.message}`).join('；') || `请求失败 ${res.status}`)
  return data
}
function show() { gate.hidden = !!token; bench.hidden = !token; if (token) loadMine() }
$('#doApply').onclick = async () => {
  const box = $('#applyResult'); box.hidden = false; box.className = 'upload-result'
  try {
    const r = await fetch('/api/v1/author/apply', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ name: $('#applyName').value, namespace: $('#applyNamespace').value, account: $('#applyAccount').value, contact: $('#applyContact').value, reason: $('#applyReason').value }) }).then(async (x) => { const d = await x.json(); if (!x.ok) throw new Error((d.errors || []).map((e) => e.message).join('；')); return d })
    box.classList.add('ok'); box.textContent = `申请 #${r.applicationId} 已提交。等所有者审核后把邀请码发给你。`
  } catch (e) { box.classList.add('bad'); box.textContent = e.message }
}
$('#doRegister').onclick = async () => {
  const box = $('#registerResult'); box.hidden = false; box.className = 'upload-result'
  try {
    const r = await fetch('/api/v1/author/register', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ inviteCode: $('#inviteCode').value, namespace: $('#namespace').value, name: $('#authorName').value, email: $('#email').value }) }).then(async (x) => { const d = await x.json(); if (!x.ok) throw new Error((d.errors || []).map((e) => e.message).join('；')); return d })
    box.classList.add('ok'); box.innerHTML = `注册成功。作者 token（只显示一次）：<br><code>${r.authorToken}</code>`
    token = r.authorToken; localStorage.setItem('storeAuthorToken', token); setTimeout(show, 1200)
  } catch (e) { box.classList.add('bad'); box.textContent = e.message }
}
$('#doLogin').onclick = async () => {
  token = $('#loginToken').value.trim()
  try { await api('/api/v1/author/me'); localStorage.setItem('storeAuthorToken', token); show() } catch (e) { token = ''; alert(e.message) }
}
$('#logout').onclick = () => { token = ''; localStorage.removeItem('storeAuthorToken'); show() }
$('#doUpload').onclick = async () => {
  const f = $('#uploadFile').files[0], mode = $('#uploadMode').value, id = $('#uploadPluginId').value.trim()
  const box = $('#uploadResult')
  if (!f) return alert('先选 zip 文件')
  if (mode === 'bundle' && !id) return alert('bundle 要填插件 id')
  box.hidden = false; box.className = 'upload-result'; box.textContent = '上传中…（bundle 可能较慢）'
  $('#doUpload').disabled = true
  try {
    const fd = new FormData(); fd.append('file', f)
    const path = mode === 'bundle' ? `/api/v1/author/releases/${encodeURIComponent(id)}` : '/api/v1/author/upload'
    const r = await api(path, { method: 'POST', body: fd })
    box.classList.add('ok'); box.textContent = r.message || `已提交：${r.pluginId || ''} ${r.version || ''}，等待所有者审核`
    $('#uploadFile').value = ''; loadMine()
  } catch (e) { box.classList.add('bad'); box.textContent = e.message } finally { $('#doUpload').disabled = false }
}
const STATUS = { approved: '已上架', unlisted: '已下架', pending: '待审核', rejected: '已驳回', yanked: '已撤回', blocked: '已拉黑' }
async function loadMine() {
  const mine = $('#mine')
  try {
    const d = await api('/api/v1/author/me'); $('#meName').textContent = d.author.name; $('#meNs').textContent = ` · ${d.author.namespace}.*`
    mine.innerHTML = ''
    if (!d.plugins.length) { mine.innerHTML = '<p class="empty">还没有插件，传一个试试</p>'; return }
    for (const p of d.plugins) {
      const card = document.createElement('article'); card.className = 'card'
      const head = document.createElement('div'); head.className = 'card-head'
      head.innerHTML = `<div><h2 class="title">${p.name}（${p.id}）</h2><p class="meta">最新 ${p.latest || '-'} · 下载 ${p.downloads || 0}</p></div>`
      const st = document.createElement('span'); st.className = 'status'; st.textContent = STATUS[p.status] || p.status; st.dataset.status = p.status; head.appendChild(st)
      if (p.status === 'approved' || p.status === 'unlisted') {
        const b = document.createElement('button'); b.className = 'btn ghost small'; b.textContent = p.status === 'approved' ? '下架' : '上架'
        b.onclick = async () => {
          if (!confirm(`${p.status === 'approved' ? '下架' : '上架'} ${p.id}？已安装实例不受影响。`)) return
          try { await api(`/api/v1/author/plugins/${encodeURIComponent(p.id)}/visibility`, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ listed: p.status !== 'approved' }) }); loadMine() } catch (e) { alert(e.message) }
        }
        head.appendChild(b)
      }
      card.appendChild(head)
      const list = document.createElement('div'); list.className = 'meta'
      list.textContent = (p.versions || []).map((v) => `v${v.version} ${STATUS[v.status] || v.status}`).join(' · ')
      card.appendChild(list); mine.appendChild(card)
    }
  } catch (e) { mine.innerHTML = `<p class="empty">${e.message}</p>` }
}
show()
