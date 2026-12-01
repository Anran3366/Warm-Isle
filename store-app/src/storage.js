import { Client } from 'minio'

/** MinIO 私有桶：pending/rejected 在 quarantine，approved 才进可下载桶。 */
const endpoint = process.env.MINIO_ENDPOINT || ''
const port = Number(process.env.MINIO_PORT || 9000)
const useSSL = String(process.env.MINIO_USE_SSL || 'false') === 'true'
const accessKey = process.env.MINIO_ACCESS_KEY || ''
const secretKey = process.env.MINIO_SECRET_KEY || ''
export const QUARANTINE_BUCKET = process.env.MINIO_BUCKET_QUARANTINE || 'nuanyu-quarantine'
export const APPROVED_BUCKET = process.env.MINIO_BUCKET_APPROVED || 'nuanyu-approved'
export const ASSET_BUCKET = process.env.MINIO_BUCKET_ASSETS || 'nuanyu-assets'

export const storageEnabled = Boolean(endpoint && accessKey && secretKey)

const client = storageEnabled
  ? new Client({ endPoint: endpoint, port, useSSL, accessKey, secretKey })
  : null

export function objectKey(pluginId, version) {
  return `${pluginId}/${version}.zip`
}

export async function ensureBuckets() {
  if (!client) return
  for (const bucket of [QUARANTINE_BUCKET, APPROVED_BUCKET, ASSET_BUCKET]) {
    if (!(await client.bucketExists(bucket))) {
      await client.makeBucket(bucket, '')
      console.log(`[storage] created bucket ${bucket}`)
    }
  }
}

export async function putQuarantine(key, buffer) {
  await client.putObject(QUARANTINE_BUCKET, key, buffer, buffer.length, {
    'Content-Type': 'application/zip',
    'X-Content-Type-Options': 'nosniff',
  })
}

export async function copyToApproved(key) {
  const { CopyConditions } = await import('minio')
  await client.copyObject(
    APPROVED_BUCKET,
    key,
    `/${QUARANTINE_BUCKET}/${key}`,
    new CopyConditions(),
  )
}

export async function getApprovedStream(key) {
  return client.getObject(APPROVED_BUCKET, key)
}

export async function statApproved(key) {
  try {
    return await client.statObject(APPROVED_BUCKET, key)
  } catch {
    return null
  }
}

export async function removeQuarantine(key) {
  try {
    await client.removeObject(QUARANTINE_BUCKET, key)
  } catch {
    /* ignore */
  }
}

/** 管理后台用：两个桶的对象数/字节数 + 最近对象。缓存由调用方做。 */
export async function storageStats(limitItems = 100) {
  if (!client) return { ok: false, storageEnabled: false }
  const buckets = []
  const items = []
  let totalObjects = 0
  let totalBytes = 0
  for (const [name, bucket] of [
    ['quarantine', QUARANTINE_BUCKET],
    ['approved', APPROVED_BUCKET],
    ['assets', ASSET_BUCKET],
  ]) {
    let objects = 0
    let bytes = 0
    const stream = client.listObjectsV2(bucket, '', true)
    for await (const obj of stream) {
      objects += 1
      bytes += Number(obj.size || 0)
      if (items.length < 5000) {
        items.push({
          bucket: name,
          bucketName: bucket,
          key: obj.name,
          size: Number(obj.size || 0),
          lastModified: obj.lastModified || null,
        })
      }
    }
    buckets.push({ name, bucket, objects, bytes })
    totalObjects += objects
    totalBytes += bytes
  }
  items.sort((a, b) => new Date(b.lastModified || 0) - new Date(a.lastModified || 0))
  return {
    ok: true,
    storageEnabled: true,
    buckets,
    total: { objects: totalObjects, bytes: totalBytes },
    items: items.slice(0, limitItems),
    at: new Date().toISOString(),
  }
}

export async function putAssetFile(key, filePath, meta = {}) {
  return client.fPutObject(ASSET_BUCKET, key, filePath, {
    'Content-Type': 'application/octet-stream',
    ...meta,
  })
}

export async function getAssetStream(key, opts = {}) {
  if (Number.isInteger(opts.Start) && Number.isInteger(opts.End)) {
    return client.getPartialObject(ASSET_BUCKET, key, opts.Start, opts.End - opts.Start + 1)
  }
  return client.getObject(ASSET_BUCKET, key)
}

export async function statAsset(key) {
  return client.statObject(ASSET_BUCKET, key)
}

export async function removeObject(key) {
  return client.removeObject(ASSET_BUCKET, key)
}

export const removeAsset = removeObject
