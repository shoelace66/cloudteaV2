const { uploadAudio } = require('./request')
// WeChat exposes one recorder. Only its current visible owner receives a transcript.
function createVoiceInput(deps) {
  let recorder, active, pending, stopping = false, generation = 0
  function setup() {
    if (recorder) return
    recorder = deps.getRecorder()
    recorder.onStop(async result => {
      stopping = false
      const session = active; active = null
      if (!session) return
      pending = session
      const stamp = generation
      session.recording(false); session.busy(true)
      const valid = () => stamp === generation && session.scope() === session.scopeId
      try { const response = await deps.upload(result.tempFilePath); if (valid()) session.success(response.transcript) }
      catch (error) { if (valid()) session.error(error.message || '语音转写失败，请使用文字输入') }
      finally { if (pending === session) { session.busy(false); pending = null } }
    })
    recorder.onError(() => { stopping = false; if (active) { active.recording(false); active.error('无法录音，请允许麦克风权限或使用文字输入'); active = null } })
  }
  return {
    start(owner) {
      setup()
      if (active || pending || stopping) { owner.error('上一段语音正在处理，请稍后重试'); return }
      generation++; active = { ...owner, scopeId: owner.scope() }; owner.recording(true)
      recorder.start({ duration: 59000, sampleRate: 16000, numberOfChannels: 1, encodeBitRate: 48000, format: 'mp3' })
    },
    stop(id) { if (active?.id === id) { stopping = true; recorder.stop() } },
    cancel(id) {
      if (active?.id === id) { active.recording(false); active = null; stopping = true; generation++; recorder.stop() }
      else if (pending?.id === id) { pending.busy(false); pending = null; generation++ }
    }
  }
}
const voice = createVoiceInput({ getRecorder: () => wx.getRecorderManager(), upload: uploadAudio })
module.exports = { voice, createVoiceInput }
