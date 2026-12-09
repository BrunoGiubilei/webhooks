import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { StatusEvento } from './StatusEvento'

describe('StatusEvento', () => {
  it('mostra o rótulo de cada status conhecido', () => {
    render(<StatusEvento status={3} />)
    expect(screen.getByText('3 sucesso')).toBeInTheDocument()
  })

  it('não quebra com status desconhecido', () => {
    render(<StatusEvento status={99} />)
    expect(screen.getByText('status 99')).toBeInTheDocument()
  })
})
