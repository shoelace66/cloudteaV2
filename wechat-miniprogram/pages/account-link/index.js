const { request } = require('../../utils/request')
const { confirm } = require('../../utils/format')

Page({
  data: { actorId: '', canApprove: false, loginCode: '', loading: true, busy: false, error: '', success: '' },
  onShow() { return this.load() },
  async load() {
    this.setData({ loading: true, error: '', actorId: '', canApprove: false })
    try {
      // A shared WeChat identity may approve a Web session; merchant business stays on Web.
      const me = await request({ url: '/api/v1/auth/me', actor: 'owner' })
      const roles = Array.isArray(me.roles) ? me.roles : []
      this.setData({ actorId: me.actorId, canApprove: roles.includes('STAFF') || roles.includes('OWNER') })
    } catch (error) { this.setData({ error: error.message }) }
    finally { this.setData({ loading: false }) }
  },
  copyAccount() {
    if (this.data.actorId) wx.setClipboardData({ data: this.data.actorId })
  },
  inputCode(event) { this.setData({ loginCode: event.detail.value.replace(/\s/g, '').toUpperCase(), error: '', success: '' }) },
  async approveLogin() {
    if (this.data.busy || !this.data.canApprove) return
    if (!/^[A-F0-9]{12}$/.test(this.data.loginCode)) {
      this.setData({ error: '请输入本人商家 Web 工作台显示的完整 12 位登录码' })
      return
    }
    const code = this.data.loginCode
    this.setData({ busy: true, error: '', success: '' })
    try {
      const decision = await confirm('确认本人电脑登录', `仅确认您本人正在使用的商家 Web 工作台。登录码：${code}。请勿替他人授权。`)
      if (!decision.confirm) return
      await request({ url: '/api/v1/auth/web-login/approve', method: 'POST', actor: 'owner', data: { code } })
      this.setData({ loginCode: '', success: '登录授权已确认，请返回本人电脑。' })
    } catch (error) { this.setData({ error: error.message }) }
    finally { this.setData({ busy: false }) }
  }
})
