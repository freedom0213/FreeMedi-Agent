import { expect, test } from '@playwright/test'
import type { HospitalSetup } from '../src/api/admin'
import { emptyWorkbenchResponse } from './admin-workbench-fixture'

test('首次登录先初始化，刷新后继续核对，完成后再准备预约', async ({ page }) => {
  const path = '/api/v1/admin/setup/initialize'
  const defaults = { scheduleDays: 90, patientDays: 28, cancellationCutoff: '23:00', checkInLead: 30 }
  let draft = { name: '', contact: '', ...defaults }
  let required = true
  const writes: string[] = []
  await page.route('**/api/**', async route => {
    const request = route.request()
    const url = new URL(request.url())
    if (url.pathname.endsWith('/auth/session')) return route.fulfill({ json: {
      adminId: '200', displayName: '技术人员', grants: [{ role: 'SYSTEM_ADMIN', departmentId: null }],
      initializationRequired: required, bookingPending: true,
    } })
    if (url.pathname.endsWith('/auth/csrf')) return route.fulfill({ json: {
      adminId: '200', headerName: 'X-CSRF-TOKEN', token: 'fixture',
    } })
    if (url.pathname.endsWith('/agent/model-config')) return route.fulfill({ json: { mode: 'DEMO' } })
    if (url.pathname === path && request.method() === 'GET') {
      const { name, contact, ...rules } = draft
      return route.fulfill({ json: { name, contact, rules, defaults, required, schemaVersion: '18' } })
    }
    if ([path, path + '/draft'].includes(url.pathname) && request.method() === 'PUT') {
      writes.push(url.pathname)
      draft = request.postDataJSON()
      if (url.pathname === path) required = false
      return route.fulfill({ status: 200, body: '' })
    }
    const workbench = emptyWorkbenchResponse(url)
    if (workbench) return route.fulfill({ json: workbench })
    throw new Error('Unexpected request: ' + url.pathname)
  })

  await page.goto('/admin')
  await expect(page).toHaveURL(/\/admin\/initialize$/)
  await expect(page.getByText('表结构版本 18', { exact: false })).toBeVisible()
  await page.getByRole('button', { name: '继续填写资料' }).click()
  await page.getByLabel('医院名称').fill('新部署医院')
  await page.getByLabel('门诊咨询电话').fill('0000-000000')
  await page.getByRole('button', { name: '保存草稿并核对' }).click()
  await expect(page.getByRole('heading', { name: '核对医院配置' })).toBeVisible()
  await page.reload()
  await expect(page.getByText('新部署医院 · 0000-000000', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: '完成初始化' }).click()
  await expect(page).toHaveURL(/\/admin$/)
  await expect(page.getByRole('heading', { name: '医院配置已完成，预约待开放' })).toBeVisible()
  await expect(page.getByRole('link', { name: '准备业务数据', exact: true })).toHaveAttribute('href', '/admin/setup')
  expect(writes).toEqual([path + '/draft', path])
})

test('用本次填写的患者查号范围检查号源并完成首次启用', async ({ page }) => {
  const base = '/api/v1/admin/setup'
  const defaults = { scheduleDays: 90, patientDays: 28, cancellationCutoff: '23:00', checkInLead: 30 }
  const setup: HospitalSetup = {
    profile: { name: '', contact: '', activatedAt: null, initializedAt: '2026-11-27T03:00:00Z' },
    rules: { ...defaults }, defaults, timezone: 'Asia/Shanghai', required: true,
    checks: { departments: 1, doctors: 1, schedules: 0 },
  }
  let failExtendedCheck = false
  const unexpected: string[] = []
  await page.route('**/api/**', async route => {
    const request = route.request()
    const url = new URL(request.url())
    const path = url.pathname
    const workbench = emptyWorkbenchResponse(url)
    if (workbench) return route.fulfill({ json: workbench })
    if (path.endsWith('/auth/session')) {
      return route.fulfill({ json: { adminId: '200', displayName: '系统管理员',
        grants: [{ role: 'SYSTEM_ADMIN', departmentId: null }] } })
    }
    if (path.endsWith('/auth/csrf')) {
      return route.fulfill({ json: { adminId: '200', headerName: 'X-CSRF-TOKEN', token: 'fixture' } })
    }
    if (path === base && request.method() === 'GET') return route.fulfill({ json: setup })
    if (path === base + '/import/preview' && request.method() === 'POST') {
      return route.fulfill({ json: { token: 'preview-token', rows: [
        { line: 2, key: 'TEST', state: 'CREATE', message: '可新增' },
      ] } })
    }
    if (path === base + '/import/commit' && request.method() === 'POST') {
      expect(request.postDataJSON()).toMatchObject({ kind: 'DEPARTMENTS', token: 'preview-token' })
      return route.fulfill({ json: 1 })
    }
    if (path === base + '/checks' && request.method() === 'GET') {
      const days = Number(url.searchParams.get('patientDays'))
      expect([28, 60]).toContain(days)
      if (days === 60 && failExtendedCheck) {
        failExtendedCheck = false
        return route.fulfill({ status: 503 })
      }
      return route.fulfill({ json: { ...setup.checks, schedules: days >= 40 ? 1 : 0 } })
    }
    if (path === base + '/activate' && request.method() === 'PUT') {
      const { name, contact, ...rules } = request.postDataJSON()
      expect({ name, contact, ...rules }).toEqual({
        ...defaults, patientDays: 60, name: '验收医院', contact: '0000-000000',
      })
      setup.profile = { ...setup.profile, name, contact, activatedAt: '2026-11-27T04:00:00Z' }
      setup.rules = rules
      setup.checks.schedules = 1
      setup.required = false
      return route.fulfill({ json: setup })
    }
    unexpected.push(path)
    return route.fulfill({ status: 500 })
  })

  await page.goto('/admin/setup')
  const activity = page.getByRole('region', { name: '启用动态' })
  await expect(activity.locator('time')).toHaveAttribute('datetime', '2026-11-27T03:00:00Z')
  await expect(activity.getByText('待开放', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: '导入基础数据', exact: true }).click()
  await page.locator('input[type="file"]').setInputFiles({
    name: 'departments.csv', mimeType: 'text/csv', buffer: Buffer.from('code,name\nTEST,示例科室\n'),
  })
  await page.getByRole('button', { name: '预览导入' }).click()
  await page.getByRole('button', { name: '确认导入' }).click()
  await expect(activity.getByText('科室 · 已导入 1 条')).toBeVisible()
  await page.getByRole('button', { name: '医院资料', exact: true }).click()
  await page.getByLabel('医院名称').fill('验收医院')
  await page.getByLabel('门诊咨询电话').fill('0000-000000')
  const review = page.getByRole('button', { name: '检查与启用', exact: true })
  const activate = page.getByRole('button', { name: '开放预约', exact: true })
  await review.click()
  await expect(page.getByText('有可用号源的开放排班 0 场')).toBeVisible()
  await expect(activate).toBeDisabled()

  const setWindow = async (days: string) => {
    await page.getByRole('button', { name: '业务规则', exact: true }).click()
    await page.getByLabel('患者查号范围（含当天）').fill(days)
    await review.click()
  }
  await setWindow('60')
  await expect(page.getByText('有可用号源的开放排班 1 场')).toBeVisible()
  await expect(activate).toBeEnabled()

  await setWindow('28')
  await expect(page.getByText('有可用号源的开放排班 0 场')).toBeVisible()
  await expect(activate).toBeDisabled()
  failExtendedCheck = true
  await setWindow('60')
  const retry = page.getByRole('button', { name: '重试检查' })
  await expect(retry).toBeVisible()
  await expect(activate).toBeDisabled()
  await retry.click()
  await expect(activate).toBeEnabled()
  await activate.click()
  await expect(page.getByText('医院资料和业务规则已生效。')).toBeVisible()
  await expect(activity.getByText('已开放', { exact: true })).toBeVisible()
  await expect(activity.locator('time').last()).toHaveAttribute('datetime', '2026-11-27T04:00:00Z')
  expect(unexpected).toEqual([])
})
