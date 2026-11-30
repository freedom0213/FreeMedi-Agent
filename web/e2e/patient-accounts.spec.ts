import { expect, test } from '@playwright/test'

test('管理员开户和重置，患者使用临时密码时先进入改密页', async ({ page }) => {
  const expiresAt = '2099-12-31T12:00:00Z'
  const row = { id: 71, username: 'preview-patient', displayName: '演示患者', status: 'ACTIVE', temporaryPasswordExpiresAt: expiresAt }
  let accountExists = false
  let signedIn = false
  await page.route('**/api/v1/**', async route => {
    const request = route.request()
    const path = new URL(request.url()).pathname
    if (path === '/api/v1/admin/auth/session') return route.fulfill({ json: {
      adminId: '10', displayName: '系统管理员', grants: [{ role: 'SYSTEM_ADMIN', departmentId: null }],
    } })
    if (path === '/api/v1/admin/auth/csrf') return route.fulfill({ json: { adminId: '10', headerName: 'X-CSRF-TOKEN', token: 'test' } })
    if (path === '/api/v1/admin/patients' && request.method() === 'GET') {
      return route.fulfill({ json: accountExists ? [row] : [] })
    }
    if (path === '/api/v1/admin/patients' && request.method() === 'POST') {
      expect(request.postDataJSON()).toEqual({ username: row.username, displayName: row.displayName })
      accountExists = true
      return route.fulfill({ status: 201, json: { password: 'Initial-Test-Password', expiresAt } })
    }
    if (path === '/api/v1/admin/patients/71/password-reset') {
      return route.fulfill({ json: { password: 'Reset-Test-Password', expiresAt } })
    }
    if (path === '/api/v1/auth/session') return signedIn
      ? route.fulfill({ json: { patientId: '71', displayName: row.displayName, mustChangePassword: true } })
      : route.fulfill({ status: 401 })
    if (path === '/api/v1/auth/csrf') {
      return route.fulfill({ json: { patientId: signedIn ? '71' : null, headerName: 'X-CSRF-TOKEN', token: 'test' } })
    }
    if (path === '/api/v1/auth/login') {
      const form = new URLSearchParams(request.postData() ?? '')
      expect(form.get('password')).toBe('Reset-Test-Password')
      signedIn = true
      return route.fulfill({ status: 204 })
    }
    if (path === '/api/v1/auth/password') {
      expect(request.postDataJSON()).toEqual({ currentPassword: 'Reset-Test-Password', newPassword: 'Self-Chosen-Test-Password' })
      signedIn = false
      return route.fulfill({ status: 204 })
    }
    if (path === '/api/v1/hospital') return route.fulfill({ json: { name: '验收医院', contact: '', bookingEnabled: true } })
    throw new Error('Unexpected API request: ' + path)
  })

  await page.goto('/admin/patients')
  await page.getByRole('button', { name: '新增患者账号' }).click()
  await page.getByLabel('登录账号').fill(row.username)
  await page.getByLabel('显示名称').fill(row.displayName)
  await page.getByRole('button', { name: '创建并生成临时密码' }).click()
  await expect(page.getByText('Initial-Test-Password', { exact: true })).toBeVisible()
  await page.getByRole('button', { name: '关闭临时密码' }).click()
  await expect(page.getByText('Initial-Test-Password', { exact: true })).toHaveCount(0)
  await page.getByRole('button', { name: '重置密码 · preview-patient' }).click()
  await page.getByRole('button', { name: '确认重置密码' }).click()
  await expect(page.getByText('Reset-Test-Password', { exact: true })).toBeVisible()

  await page.goto('/booking')
  await page.getByLabel('账号', { exact: true }).fill(row.username)
  await page.getByLabel('密码', { exact: true }).fill('Reset-Test-Password')
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/account\/password$/)
  await page.getByLabel('临时密码', { exact: true }).fill('Reset-Test-Password')
  await page.getByLabel('新密码', { exact: true }).fill('Self-Chosen-Test-Password')
  await page.getByLabel('确认新密码').fill('Self-Chosen-Test-Password')
  await page.getByRole('button', { name: '保存新密码' }).click()
  await expect(page.getByText('密码已修改，请使用新密码登录。')).toBeVisible()
})
