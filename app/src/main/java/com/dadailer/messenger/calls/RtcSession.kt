package com.dadailer.messenger.calls

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import org.webrtc.*

// Медиа идут напрямую между устройствами. Firestore получает только SDP, не звук и видео.
internal class RtcSession(
    context: Context, private val video: Boolean, useStun: Boolean,
    private val localSdp: (String) -> Unit, private val connection: (String) -> Unit,
    private val failure: (String) -> Unit
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val previousMode = audioManager.mode
    private val previousSpeaker = audioManager.isSpeakerphoneOn
    private val previousMute = audioManager.isMicrophoneMute
    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var pc: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var audioTrack: AudioTrack? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var remoteTrack: VideoTrack? = null
    private var capturer: CameraVideoCapturer? = null
    private var helper: SurfaceTextureHelper? = null
    var localRenderer: SurfaceViewRenderer? = null; private set
    var remoteRenderer: SurfaceViewRenderer? = null; private set
    private var closed = false
    private var localSet = false
    private var published = false
    private var remoteSet = false
    private val gatherDeadline = Runnable { publishIfReady(true) }
    private val observer = object : PeerConnection.Observer {
        override fun onSignalingChange(state: PeerConnection.SignalingState) {}
        override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = onMain {
            connection(state.name)
        }
        override fun onIceConnectionReceivingChange(receiving: Boolean) {}
        override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = onMain {
            if (state == PeerConnection.IceGatheringState.COMPLETE) publishIfReady(false)
        }
        override fun onIceCandidate(candidate: IceCandidate) {} // candidates are included in final SDP
        override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) {}
        override fun onAddStream(stream: MediaStream) { stream.videoTracks.firstOrNull()?.let { attachRemote(it) } }
        override fun onRemoveStream(stream: MediaStream) {}
        override fun onDataChannel(channel: DataChannel) {}
        override fun onRenegotiationNeeded() {}
        override fun onTrack(transceiver: RtpTransceiver) {
            (transceiver.receiver.track() as? VideoTrack)?.let { attachRemote(it) }
        }
        override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
            (receiver.track() as? VideoTrack)?.let { attachRemote(it) }
        }
    }
    init {
        try {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(app).createInitializationOptions())
            val e = EglBase.create(); egl = e
            val f = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(e.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(e.eglBaseContext))
                .createPeerConnectionFactory(); factory = f
            val servers = if (useStun) listOf(PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer()) else emptyList()
            val config = PeerConnection.RTCConfiguration(servers).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
            val peer = f.createPeerConnection(config, observer) ?: error("Не удалось создать WebRTC")
            pc = peer
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = video
            audioManager.isMicrophoneMute = false
            val a = f.createAudioSource(MediaConstraints()); audioSource = a
            val track = f.createAudioTrack("audio", a); audioTrack = track
            peer.addTrack(track, listOf("dadailer"))
            if (video) {
                val local = SurfaceViewRenderer(context); localRenderer = local
                local.init(e.eglBaseContext, null); local.setMirror(true); local.setZOrderMediaOverlay(true)
                local.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                val remote = SurfaceViewRenderer(context); remoteRenderer = remote
                remote.init(e.eglBaseContext, null); remote.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                val enumerator: CameraEnumerator = if (Camera2Enumerator.isSupported(app)) Camera2Enumerator(app) else Camera1Enumerator(true)
                val names = enumerator.deviceNames.toList()
                val camera = (names.filter { enumerator.isFrontFacing(it) } + names).distinct()
                    .firstNotNullOfOrNull { enumerator.createCapturer(it, null) } ?: error("Камера недоступна")
                capturer = camera
                val h = SurfaceTextureHelper.create("DadailerCamera", e.eglBaseContext); helper = h
                val source = f.createVideoSource(false); videoSource = source
                camera.initialize(h, app, source.capturerObserver)
                camera.startCapture(640, 480, 20)
                val v = f.createVideoTrack("video", source); videoTrack = v
                v.addSink(local); peer.addTrack(v, listOf("dadailer"))
            }
        } catch (e: Throwable) {
            close(); throw IllegalStateException("Не удалось запустить звонок: ${e.message.orEmpty()}", e)
        }
    }
    private fun onMain(block: () -> Unit) { main.post { if (!closed) block() } }
    private fun attachRemote(track: VideoTrack) = onMain {
        if (remoteTrack !== track) {
            remoteRenderer?.let { renderer -> remoteTrack?.removeSink(renderer); track.addSink(renderer) }
            remoteTrack = track
        }
    }
    private fun sdpObserver(created: (SessionDescription) -> Unit = {}, set: () -> Unit = {}) = object : SdpObserver {
        override fun onCreateSuccess(sdp: SessionDescription) = onMain { created(sdp) }
        override fun onSetSuccess() = onMain { set() }
        override fun onCreateFailure(error: String) = onMain { failure("Ошибка SDP: $error") }
        override fun onSetFailure(error: String) = onMain { failure("Ошибка SDP: $error") }
    }
    private fun setLocal(sdp: SessionDescription) {
        pc?.setLocalDescription(sdpObserver(set = {
            localSet = true
            publishIfReady(false)
            if (!published) main.postDelayed(gatherDeadline, 8_000)
        }), sdp)
    }
    private fun publishIfReady(deadline: Boolean) {
        val peer = pc ?: return
        if (closed || published || !localSet || (!deadline && peer.iceGatheringState() != PeerConnection.IceGatheringState.COMPLETE)) return
        val description = peer.localDescription ?: return
        published = true; main.removeCallbacks(gatherDeadline); localSdp(description.description)
    }
    fun offer() { pc?.createOffer(sdpObserver(created = ::setLocal), MediaConstraints()) }
    fun answer(offer: String) {
        pc?.setRemoteDescription(sdpObserver(set = {
            remoteSet = true; pc?.createAnswer(sdpObserver(created = ::setLocal), MediaConstraints())
        }), SessionDescription(SessionDescription.Type.OFFER, offer))
    }
    fun receiveAnswer(answer: String) {
        if (remoteSet) return
        remoteSet = true
        pc?.setRemoteDescription(sdpObserver(), SessionDescription(SessionDescription.Type.ANSWER, answer))
    }
    fun mute(muted: Boolean) { audioTrack?.setEnabled(!muted) }
    fun speaker(on: Boolean) { audioManager.isSpeakerphoneOn = on }
    fun camera(on: Boolean) {
        videoTrack?.setEnabled(on)
        runCatching { if (on) capturer?.startCapture(640, 480, 20) else capturer?.stopCapture() }
            .onFailure { failure("Не удалось переключить камеру") }
    }
    fun switchCamera() { capturer?.switchCamera(null) }
    fun close() {
        if (closed) return
        closed = true; main.removeCallbacksAndMessages(null)
        runCatching { capturer?.stopCapture() }; runCatching { capturer?.dispose() }
        runCatching { localRenderer?.let { videoTrack?.removeSink(it) } }
        runCatching { remoteRenderer?.let { remoteTrack?.removeSink(it) } }
        runCatching { pc?.close() }; runCatching { pc?.dispose() }; pc = null
        runCatching { localRenderer?.release() }; runCatching { remoteRenderer?.release() }
        runCatching { videoTrack?.dispose() }; runCatching { audioTrack?.dispose() }
        runCatching { videoSource?.dispose() }; runCatching { audioSource?.dispose() }
        runCatching { helper?.dispose() }; runCatching { factory?.dispose() }; runCatching { egl?.release() }
        runCatching { audioManager.mode = previousMode; audioManager.isSpeakerphoneOn = previousSpeaker; audioManager.isMicrophoneMute = previousMute }
    }
}
