import { expect, test } from '@playwright/test'

test('新患者可即时检查账号和密码，注册并登录后回到原预约页', async ({ page }) => {
  const account = { username: 'new-patient', displayName: '新患者', password: 'Synthetic-Patient!2026' }
  let registered = false
  let signedIn = false
  await page.setViewportSize({ width: 375, height: 812 })
  await page.route('**/api/v1/**', async route => {
    const request = route.request()
    const path = new URL(request.url()).pathname
    if (path === '/api/v1/auth/session') return signedIn
      ? route.fulfill({ json: { patientId: '72', displayName: account.displayName, mustChangePassword: false } })
      : route.fulfill({ status: 401 })
    if (path === '/api/v1/auth/csrf') {
      return route.fulfill({ json: { patientId: null, headerName: 'X-CSRF-TOKEN', token: 'test' } })
    }
    if (path === '/api/v1/auth/register/availability') {
      expect(request.headers()['x-csrf-token']).toBe('test')
      const input = request.postDataJSON()
      expect(Object.keys(input)).toEqual(['username'])
      if (input.username === 'lookup-offline') return route.fulfill({ status: 503 })
      return route.fulfill({ json: { available: input.username !== 'taken-patient' } })
    }
    if (path === '/api/v1/auth/register') {
      expect(request.headers()['x-csrf-token']).toBe('test')
      const input = request.postDataJSON()
      if (input.username === 'just-taken-patient') {
        return route.fulfill({ status: 409, json: { error: '该账号已被使用，请换一个账号。' } })
      }
      expect(input).toEqual(account)
      registered = true
      return route.fulfill({ status: 201 })
    }
    if (path === '/api/v1/auth/login') {
      expect(registered).toBe(true)
      const form = new URLSearchParams(request.postData() ?? '')
      expect(form.get('username')).toBe(account.username)
      expect(form.get('password')).toBe(account.password)
      signedIn = true
      return route.fulfill({ status: 204 })
    }
    if (path === '/api/v1/hospital') return route.fulfill({ json: { name: '验收医院', contact: '', bookingEnabled: true } })
    if (path === '/api/v1/departments') return route.fulfill({ json: [] })
    throw new Error('Unexpected API request: ' + path)
  })

  await page.goto('/booking?from=registration')
  await page.getByRole('link', { name: '注册患者账号' }).click()
  await expect(page.getByRole('heading', { name: '注册患者账号' })).toBeVisible()
  await page.getByRole('link', { name: '返回登录' }).click()
  await expect(page).toHaveURL(/\/login\?next=/)
  await page.getByRole('link', { name: '注册患者账号' }).click()
  const username = page.getByLabel('账号', { exact: true })
  const password = page.getByLabel('密码', { exact: true })
  const confirmation = page.getByLabel('确认密码', { exact: true })
  const submit = page.getByRole('button', { name: '注册', exact: true })
  await username.fill('非法账号')
  await expect(page.getByRole('status').filter({ hasText: '账号格式有误' })).toBeVisible()
  await username.fill('taken-patient')
  await expect(page.getByRole('status').filter({ hasText: '正在检查账号' })).toBeVisible()
  await expect(page.getByRole('status').filter({ hasText: '该账号已被使用' })).toBeVisible()
  await expect(submit).toBeDisabled()
  await username.fill('lookup-offline')
  await expect(page.getByRole('status').filter({ hasText: '暂时无法检查账号' })).toBeVisible()

  await page.getByLabel('显示名称').fill(account.displayName)
  await password.fill('eight888')
  await expect(page.getByRole('status').filter({ hasText: '当前 8 个' })).toBeVisible()
  const showPassword = page.getByRole('button', { name: '显示密码', exact: true })
  const hidePassword = page.getByRole('button', { name: '隐藏密码', exact: true })
  await expect(password).toHaveAttribute('type', 'password')
  await expect(showPassword.locator('svg.lucide-eye-closed-icon')).toBeVisible()
  await showPassword.press('Space')
  await expect(password).toHaveAttribute('type', 'text')
  await expect(hidePassword.locator('svg.lucide-eye-icon')).toBeVisible()
  await hidePassword.click()
  await expect(password).toHaveAttribute('type', 'password')
  await password.fill('密'.repeat(25))
  await expect(page.getByRole('status').filter({ hasText: '密码超过 72 个' })).toBeVisible()
  await password.fill(account.password)
  await expect(page.getByRole('status').filter({ hasText: '密码符合要求' })).toBeVisible()
  await confirmation.fill('different-password')
  await expect(page.getByRole('status').filter({ hasText: '两次输入的密码不一致' })).toBeVisible()
  await expect(submit).toBeDisabled()
  await confirmation.fill(account.password)
  await expect(submit).toBeEnabled()
  await page.getByRole('button', { name: '显示确认密码' }).click()
  await expect(confirmation).toHaveAttribute('type', 'text')
  await page.getByRole('button', { name: '隐藏确认密码' }).click()

  await username.fill('just-taken-patient')
  await expect(page.getByRole('status').filter({ hasText: '此账号可用' })).toBeVisible()
  await submit.click()
  await expect(page.getByRole('status').filter({ hasText: '该账号已被使用' })).toBeVisible()
  await username.fill(account.username)
  await expect(page.getByRole('status').filter({ hasText: '此账号可用' })).toBeVisible()
  await submit.click()
  await expect(page.getByRole('status').filter({ hasText: '注册成功，请使用刚创建的账号登录。' })).toBeVisible()
  await expect(page.getByLabel('账号', { exact: true })).toHaveValue(account.username)
  await expect(page.getByLabel('密码', { exact: true })).toHaveValue('')
  await password.fill(account.password)
  await expect(password).toHaveAttribute('type', 'password')
  await expect(showPassword.locator('svg.lucide-eye-closed-icon')).toBeVisible()
  await showPassword.click()
  await expect(password).toHaveAttribute('type', 'text')
  await expect(hidePassword.locator('svg.lucide-eye-icon')).toBeVisible()
  await hidePassword.click()
  await page.getByRole('button', { name: '登录', exact: true }).click()
  await expect(page).toHaveURL(/\/booking\?from=registration$/)
  await expect(page.getByRole('button', { name: '退出登录' })).toBeVisible()
})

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
