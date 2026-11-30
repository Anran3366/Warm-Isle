import { Client } from 'minio'

/** MinIO 私有桶：pending/rejected 在 quarantine，approved 才进可下载桶。 */
const endpoint = process.env.MINIO_ENDPOINT || ''
const port = Number(process.env.MINIO_PORT || 9000)
const useSSL = String(process.env.MINIO_USE_SSL || 'false') === 'true'
const accessKey = process.env.MINIO_ACCESS_KEY || ''
const secretKey = process.env.MINIO_SECRET_KEY || ''
export const QUARANTINE_BUCKET = process.env.MINIO_BUCKET_QUARANTINE || 'nuanyu-quarantine'
export const APPROVED_BUCKET = process.env.MINIO_BUCKET_APPROVED || 'nuanyu-approved'

export const storageEnabled = Boolean(endpoint && accessKey && secretKey)

const client = storageEnabled
  ? new Client({ endPoint: endpoint, port, useSSL, accessKey, secretKey })
  : null

export function objectKey(pluginId, version) {
  return `${pluginId}/${version}.zip`
}

export async function ensureBuckets() {
  if (!client) return
  for (const bucket of [QUARANTINE_BUCKET, APPROVED_BUCKET]) {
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
