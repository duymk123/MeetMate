import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { MicLevelMeter } from './mic-level-meter'

describe('MicLevelMeter', () => {
  it('hiện mức âm lượng cho trình đọc màn hình', () => {
    render(<MicLevelMeter level={0.1} />)
    expect(screen.getByRole('meter', { name: 'Mức âm lượng mic' })).toHaveAttribute('aria-valuenow', '67')
  })
})
