class_name EngineAudio
extends AudioStreamPlayer
## Real-time synthesized V8 engine + tyre squeal (no sound files).

const RATE := 22050.0
var playback: AudioStreamGeneratorPlayback
var target_rpm := 900.0
var target_throttle := 0.0
var target_skid := 0.0
var rpm := 900.0
var throttle := 0.0
var skid := 0.0
var phase := 0.0
var sub_phase := 0.0
var squeal_phase := 0.0
var wobble := 0.0
var low_pass := 0.0
var noise_lp := 0.0
var seed_state := 22222


func _ready() -> void:
	var gen := AudioStreamGenerator.new()
	gen.mix_rate = RATE
	gen.buffer_length = 0.15
	stream = gen
	volume_db = -3.0
	play()
	playback = get_stream_playback()


func set_params(p_rpm: float, p_throttle: float, p_skid: float) -> void:
	target_rpm = p_rpm
	target_throttle = p_throttle
	target_skid = p_skid


func _process(_dt: float) -> void:
	if playback == null:
		return
	var frames := playback.get_frames_available()
	if frames <= 0:
		return
	var buf := PackedVector2Array()
	buf.resize(frames)
	var inv := 1.0 / RATE
	for i in frames:
		rpm += (target_rpm - rpm) * 0.003
		throttle += (target_throttle - throttle) * 0.002
		skid += (target_skid - skid) * 0.0016
		var fire := rpm / 60.0 * 4.0  # V8: 4 firing pulses per revolution
		phase += fire * inv
		if phase >= 1.0:
			phase -= 1.0
		sub_phase += fire * 0.5 * inv
		if sub_phase >= 1.0:
			sub_phase -= 1.0
		seed_state = (seed_state * 1103515245 + 12345) & 0x7fffffff
		var noise := float(seed_state & 0xffff) / 32767.5 - 1.0
		noise_lp += (noise - noise_lp) * 0.4
		var pulse := exp(-phase * 7.0) * 2.0 - 0.3
		var tone := 0.45 * sin(TAU * phase) + 0.25 * sin(2.0 * TAU * phase + 0.5) + 0.22 * sin(TAU * sub_phase)
		var intake := noise_lp * (0.15 + 0.6 * throttle) * (0.5 + 0.5 * pulse)
		var amp := 0.25 + 0.55 * throttle
		var raw := (tone * 0.65 + pulse * 0.35) * amp + intake * 0.3
		low_pass += (raw - low_pass) * (0.22 + 0.55 * throttle)
		wobble += 7.0 * inv
		if wobble >= 1.0:
			wobble -= 1.0
		squeal_phase += (1150.0 + 120.0 * sin(TAU * wobble)) * inv
		if squeal_phase >= 1.0:
			squeal_phase -= 1.0
		var squeal := (sin(TAU * squeal_phase) * 0.22 + noise * 0.06) * skid
		var s := clampf(low_pass * 0.8 + squeal, -1.0, 1.0) * 0.7
		buf[i] = Vector2(s, s)
	playback.push_buffer(buf)
