Component({
  properties: { active: { type: Boolean, value: false, observer(value) { if (value && this.ready) this.start(); else if (!value) this.stop() } } },
  lifetimes: { ready() { this.ready = true; if (this.data.active) this.start() }, detached() { this.stop() } },
  pageLifetimes: { hide() { if (this.data.active) this.skip() } },
  methods: {
    noop() {}, stop() { clearTimeout(this.timer); this.generation = (this.generation || 0) + 1; if (this.canvas && this.frame) this.canvas.cancelAnimationFrame(this.frame) },
    skip() { this.stop(); this.triggerEvent('done') },
    start() {
      this.stop(); const generation = this.generation
      this.timer = setTimeout(() => this.skip(), 1200)
      wx.nextTick(() => this.createSelectorQuery().select('#brandCanvas').fields({ node: true, size: true }).exec(result => {
        const value = result[0]; if (!value?.node || generation !== this.generation) return
        const canvas = this.canvas = value.node, ctx = canvas.getContext('2d'), ratio = wx.getWindowInfo().pixelRatio || 1
        canvas.width = value.width * ratio; canvas.height = value.height * ratio; ctx.scale(ratio, ratio)
        const width = value.width, height = value.height, started = Date.now()
        const draw = () => {
          if (generation !== this.generation) return
          const progress = Math.min((Date.now() - started) / 1000, 1), ease = 1 - Math.pow(1 - progress, 3)
          ctx.clearRect(0, 0, width, height)
          for (let i = 0; i < 34; i++) {
            const angle = i * 2.399, radius = 110 + (i % 5) * 22, destination = 60 + (i % 3) * 14
            const distance = radius * (1 - ease) + destination * ease
            const x = width / 2 + Math.cos(angle + progress * .35) * distance, y = height * .46 + Math.sin(angle + progress * .35) * distance
            ctx.save(); ctx.translate(x, y); ctx.rotate(angle + progress); ctx.globalAlpha = .15 + (i % 4) * .1
            ctx.fillStyle = i % 3 === 0 ? '#dcc087' : '#a8c599'; ctx.beginPath(); ctx.ellipse(0, 0, 3, 8, 0, 0, Math.PI * 2); ctx.fill(); ctx.restore()
          }
          ctx.strokeStyle = '#d2bd7b33'; ctx.lineWidth = 1; ctx.beginPath(); ctx.arc(width / 2, height * .46, 100 + 10 * progress, 0, Math.PI * 2); ctx.stroke()
          this.frame = canvas.requestAnimationFrame(draw)
        }; draw()
      }))
    }
  }
})
