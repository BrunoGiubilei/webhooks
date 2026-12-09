import { expect, test } from '@playwright/test'

// Fluxo real contra a API local (8080): login, leitura, escrita e DLT.
test.beforeEach(async ({ page }) => {
  await page.goto('/login')
  await page.getByLabel('Usuário').fill('admin')
  await page.getByLabel('Senha').fill('admin123')
  await page.getByRole('button', { name: 'Entrar' }).click()
  await expect(page.getByText('Bem-vindo,')).toBeVisible()
})

test('login e navegação entre páginas', async ({ page }) => {
  await page.getByRole('link', { name: 'Eventos recebidos' }).click()
  await expect(page.getByRole('heading', { name: 'Eventos recebidos' })).toBeVisible()
  await expect(page.getByRole('table')).toBeVisible()
})

test('filtra eventos por status', async ({ page }) => {
  await page.getByRole('link', { name: 'Eventos recebidos' }).click()
  await page.getByRole('checkbox', { name: '4 erro' }).check()
  await page.getByRole('button', { name: 'Filtrar' }).click()
  await expect(page.getByRole('cell', { name: '4 erro' }).first()).toBeVisible()
})

test('envia um evento pelo console', async ({ page }) => {
  await page.getByRole('link', { name: 'Gerar eventos' }).click()
  await page.getByRole('button', { name: 'Body de estoque' }).click()
  await page.getByLabel('Evento', { exact: true }).selectOption('ESTOQUE')
  await page.getByRole('button', { name: 'Assinar e enviar' }).click()
  await expect(page.getByText('202 - evento aceito')).toBeVisible()
})

test('reprocessa uma mensagem da DLT', async ({ page }) => {
  await page.getByRole('link', { name: 'DLT' }).click()
  await expect(page.getByRole('heading', { name: 'DLT (dead letter topic)' })).toBeVisible()
  const botao = page.getByRole('button', { name: 'Reprocessar' }).first()
  // A listagem da DLT consulta o Kafka (até 1,5 s): espera o botão existir de verdade.
  const temMensagem = await botao
    .waitFor({ state: 'visible', timeout: 5000 })
    .then(() => true)
    .catch(() => false)
  test.skip(!temMensagem, 'DLT vazia neste ambiente')
  await botao.click()
  await expect(page.getByText('republicada em')).toBeVisible()
})
