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

test('dispara um cenário multi-evento', async ({ page }) => {
  await page.getByRole('link', { name: 'Gerar eventos' }).click()
  await page.getByRole('tab', { name: 'Cenário multi-evento' }).click()
  await page.getByRole('button', { name: 'Fluxo completo (sequencial)' }).click()
  await expect(page.getByLabel('Evento do item 1')).toHaveValue('PRODUTOS')
  await page.getByRole('button', { name: 'Disparar 4 eventos' }).click()
  // Sequencial: 4 chamadas HTTP aceitas pelo console (o processamento é assíncrono).
  await expect(page.getByText('202 aceito')).toHaveCount(4)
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

// Paridade com as paginas do console Streamlit: nenhuma rota da SPA pode quebrar.
const ROTAS: Array<[string, string]> = [
  ['/', 'Início'],
  ['/eventos', 'Gerar eventos'],
  ['/recebidos', 'Eventos recebidos'],
  ['/dlt', 'DLT (dead letter topic)'],
  ['/estoque', 'Estoque'],
  ['/metricas', 'Métricas'],
  ['/cadastros', 'Cadastros'],
  ['/produtos', 'Produtos'],
  ['/clientes-finais', 'Clientes finais'],
  ['/integracoes', 'Integrações'],
  ['/usuarios', 'Usuários'],
]

for (const [rota, titulo] of ROTAS) {
  test(`carrega a rota ${rota}`, async ({ page }) => {
    // goto recarrega o documento inteiro: também prova o fallback de rota.
    await page.goto(rota)
    await expect(page.getByRole('heading', { name: titulo, exact: true })).toBeVisible()
  })
}
