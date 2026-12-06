extends Node3D
## Builds the world at start (sky, sun, track, cars) and runs a 3-lap race against AI.

const TOTAL_LAPS := 3
const NUM_AI := 5
enum State { COUNTDOWN, RACING, FINISHED }

const AI_COLORS := [Color(0.02, 0.1, 0.6), Color(0.85, 0.45, 0.02), Color(0.05, 0.4, 0.08),
	Color(0.75, 0.75, 0.78), Color(0.03, 0.03, 0.03), Color(0.4, 0.05, 0.5)]
const AI_NAMES := ["M. Rossi", "K. Tanaka", "L. Weber", "J. Park", "A. Silva", "E. Novak"]

var track: Track
var cars: Array[Car] = []
var player: Car
var camera: Camera3D
var hud: Hud
var skid_marks: SkidMarks
var engine_audio: EngineAudio
var state := State.COUNTDOWN
var state_time := 0.0
var clock := 0.0
var race_start := 0.0
var finished_count := 0
var cam_mode := 0
var cam_pos := Vector3.ZERO
var mobile := false
var autotest := false
var autotest_log_timer := 0.0
var shot_prefix := ""
const SUN_DIR := Vector3(0.372, 0.743, -0.556)
var shot_times: Array[float] = [9.0, 12.0, 16.0, 26.0]


func _enter_tree() -> void:
	_setup_input()


func _ready() -> void:
	autotest = "--autotest" in OS.get_cmdline_user_args()
	for a in OS.get_cmdline_user_args():
		if a.begins_with("--shot="):
			shot_prefix = a.substr(7)
			autotest = true
	mobile = OS.has_feature("mobile") or RenderingServer.get_current_rendering_method() != "forward_plus"
	_setup_environment()
	track = Track.new()
	add_child(track)
	track.build(mobile)
	skid_marks = SkidMarks.new()
	add_child(skid_marks)
	_spawn_cars()
	camera = Camera3D.new()
	camera.far = 6000.0
	camera.physics_interpolation_mode = Node.PHYSICS_INTERPOLATION_MODE_OFF
	camera.near = 0.1
	add_child(camera)
	camera.current = true
	engine_audio = EngineAudio.new()
	add_child(engine_audio)
	hud = Hud.new()
	add_child(hud)
	hud.setup(self)
	restart_race()


# ------------------------------------------------------------ setup

func _add_action(action: String, keys: Array, buttons := [], axes := []) -> void:
	if not InputMap.has_action(action):
		InputMap.add_action(action, 0.2)
	for k in keys:
		var e := InputEventKey.new()
		e.physical_keycode = k
		InputMap.action_add_event(action, e)
	for b in buttons:
		var e := InputEventJoypadButton.new()
		e.button_index = b
		InputMap.action_add_event(action, e)
	for a in axes:
		var e := InputEventJoypadMotion.new()
		e.axis = a[0]
		e.axis_value = a[1]
		InputMap.action_add_event(action, e)


func _setup_input() -> void:
	_add_action("accelerate", [KEY_W, KEY_UP], [], [[JOY_AXIS_TRIGGER_RIGHT, 1.0]])
	_add_action("brake", [KEY_S, KEY_DOWN], [], [[JOY_AXIS_TRIGGER_LEFT, 1.0]])
	_add_action("steer_left", [KEY_A, KEY_LEFT], [], [[JOY_AXIS_LEFT_X, -1.0]])
	_add_action("steer_right", [KEY_D, KEY_RIGHT], [], [[JOY_AXIS_LEFT_X, 1.0]])
	_add_action("handbrake", [KEY_SPACE], [JOY_BUTTON_A])
	_add_action("camera", [KEY_C], [JOY_BUTTON_Y])
	_add_action("reset_car", [KEY_R], [JOY_BUTTON_BACK])
	_add_action("toggle_tcs", [KEY_T])
	_add_action("restart", [KEY_ENTER, KEY_KP_ENTER], [JOY_BUTTON_START])
	_add_action("quit", [KEY_ESCAPE])


func _setup_environment() -> void:
	# Poly Haven "Kloofendal 48d Partly Cloudy (Pure Sky)" HDRI, CC0
	var sky_mat := PanoramaSkyMaterial.new()
	sky_mat.panorama = load("res://assets/sky/sky_2k.hdr")
	sky_mat.energy_multiplier = 1.0
	var sky := Sky.new()
	sky.sky_material = sky_mat
	sky.radiance_size = Sky.RADIANCE_SIZE_128 if mobile else Sky.RADIANCE_SIZE_256
	var env := Environment.new()
	env.background_mode = Environment.BG_SKY
	env.sky = sky
	env.ambient_light_source = Environment.AMBIENT_SOURCE_SKY
	env.reflected_light_source = Environment.REFLECTION_SOURCE_SKY
	env.tonemap_mode = Environment.TONE_MAPPER_ACES
	env.tonemap_white = 6.0
	env.glow_enabled = true
	env.glow_intensity = 0.4
	env.fog_enabled = true
	env.fog_light_color = Color(0.68, 0.76, 0.88)
	env.fog_density = 0.0002
	env.fog_aerial_perspective = 0.35
	env.fog_sky_affect = 0.2
	if not mobile:
		env.ssao_enabled = true
		env.ssr_enabled = true
		env.sdfgi_enabled = true
		env.sdfgi_use_occlusion = true
	var we := WorldEnvironment.new()
	we.environment = env
	add_child(we)

	var sun := DirectionalLight3D.new()
	# aligned with the sun in the HDRI (u = 0.594, elevation 48 deg)
	sun.basis = Basis.looking_at(-SUN_DIR, Vector3.UP)
	sun.light_energy = 1.6
	sun.light_color = Color(1.0, 0.96, 0.9)
	sun.light_angular_distance = 0.6
	sun.shadow_enabled = true
	sun.directional_shadow_max_distance = 120.0 if mobile else 300.0
	sun.directional_shadow_mode = DirectionalLight3D.SHADOW_PARALLEL_2_SPLITS if mobile else DirectionalLight3D.SHADOW_PARALLEL_4_SPLITS
	add_child(sun)
	get_viewport().msaa_3d = Viewport.MSAA_2X if mobile else Viewport.MSAA_4X


func _spawn_cars() -> void:
	var total := NUM_AI + 1
	for i in total:
		var car := Car.new()
		car.track = track
		car.skid_marks = skid_marks
		if i == total - 1:  # player starts at the back of the grid
			car.driver_name = "YOU"
			car.body_color = Color(0.75, 0.02, 0.02)
			car.is_player = true
			car.ai = autotest
			car.ai_skill = 0.95
			player = car
		else:
			car.ai = true
			car.ai_skill = 0.97 - 0.02 * i
			car.ai_lane = -1.2 if i % 2 == 0 else 1.2
			car.body_color = AI_COLORS[i % AI_COLORS.size()]
			car.driver_name = AI_NAMES[i % AI_NAMES.size()]
		car.transform = track.grid_transform(i)
		add_child(car)
		cars.append(car)


func restart_race() -> void:
	for i in cars.size():
		var car := cars[i]
		car.place(track.grid_transform(i))
		car.input_locked = true
		car.laps_done = -1
		car.last_dist = track.distance_at(car.global_position, track.closest_index(car.global_position))
		car.passed_half = true
		car.lap_start = clock
		car.last_lap = 0.0
		car.best_lap = 0.0
		car.finished = false
		car.finish_order = 0
		car.finish_time = 0.0
	skid_marks.clear()
	finished_count = 0
	state = State.COUNTDOWN
	state_time = 0.0
	race_start = clock
	cam_pos = player.global_position + Vector3(0, 3, 8)


func race_time() -> float:
	return 0.0 if state == State.COUNTDOWN else clock - race_start


# ------------------------------------------------------------ race logic

func _physics_process(dt: float) -> void:
	clock += dt
	state_time += dt
	if state == State.COUNTDOWN and state_time >= 3.0:
		state = State.RACING
		state_time = 0.0
		race_start = clock
		for c in cars:
			c.input_locked = false
			c.lap_start = clock
	if state != State.COUNTDOWN:
		for c in cars:
			_update_progress(c)
	_update_positions()
	if state == State.RACING and player.finished:
		state = State.FINISHED
		state_time = 0.0
	engine_audio.set_params(player.engine_rpm, player.throttle_cmd, player.skid_amount)
	if autotest:
		_autotest_step(dt)


func _update_progress(c: Car) -> void:
	var L := track.length
	c.track_index = track.closest_index(c.global_position, c.track_index)
	var d := track.distance_at(c.global_position, c.track_index)
	if d > 0.4 * L and d < 0.6 * L:
		c.passed_half = true
	if c.last_dist > 0.75 * L and d < 0.25 * L and c.passed_half:
		c.laps_done += 1
		c.passed_half = false
		if c.laps_done >= 1:
			var lap := clock - c.lap_start
			c.last_lap = lap
			if c.best_lap <= 0.0 or lap < c.best_lap:
				c.best_lap = lap
		c.lap_start = clock
		if c.laps_done >= TOTAL_LAPS and not c.finished:
			c.finished = true
			finished_count += 1
			c.finish_order = finished_count
			c.finish_time = clock - race_start
	elif c.last_dist < 0.25 * L and d > 0.75 * L and not c.passed_half:
		c.laps_done -= 1
		c.passed_half = true
	c.last_dist = d
	c.progress = c.laps_done * L + d


func _update_positions() -> void:
	var sorted: Array[Car] = cars.duplicate()
	sorted.sort_custom(func(a: Car, b: Car) -> bool:
		if a.finished != b.finished:
			return a.finished
		if a.finished:
			return a.finish_order < b.finish_order
		return a.progress > b.progress)
	for i in sorted.size():
		sorted[i].rank = i + 1


func _unhandled_input(event: InputEvent) -> void:
	if event.is_action_pressed("camera"):
		cam_mode = (cam_mode + 1) % 2
	elif event.is_action_pressed("restart") and state == State.FINISHED and state_time > 1.0:
		restart_race()
	elif event.is_action_pressed("quit") and not OS.has_feature("mobile"):
		get_tree().quit()


# ------------------------------------------------------------ camera

func _process(dt: float) -> void:
	if player == null:
		return
	# touch RESTART button goes through Input actions
	if Input.is_action_just_pressed("restart") and state == State.FINISHED and state_time > 1.0:
		restart_race()
	var t := player.get_global_transform_interpolated()
	var fwd := -t.basis.z
	fwd.y = 0.0
	fwd = fwd.normalized()
	var vel := player.linear_velocity
	vel.y = 0.0
	var look := fwd
	if vel.length() > 3.0 and vel.normalized().dot(fwd) > 0.0:
		look = fwd.lerp(vel.normalized(), 0.35).normalized()
	var target := t.origin - look * 6.3 + Vector3.UP * 2.1
	if cam_mode == 0:
		cam_pos = cam_pos.lerp(target, 1.0 - exp(-dt * 7.0))
		camera.global_position = cam_pos
		camera.look_at(t.origin + fwd * 3.0 + Vector3.UP * 0.8, Vector3.UP)
		camera.fov = lerpf(70.0, 86.0, clampf(player.speed_kmh() / 280.0, 0.0, 1.0))
	else:
		cam_pos = target
		# cockpit view from the central driving seat
		camera.global_transform = Transform3D(t.basis * Basis(Vector3.RIGHT, deg_to_rad(-3.0)), t * CarModel.COCKPIT_EYE)
		camera.fov = 58.0


# ------------------------------------------------------------ headless self-test

func _autotest_step(dt: float) -> void:
	if shot_prefix != "":
		if shot_times.size() > 0 and clock >= shot_times[0]:
			var n := 4 - shot_times.size()
			cam_mode = 1 if n == 2 else 0
			shot_times.pop_front()
			await RenderingServer.frame_post_draw
			get_viewport().get_texture().get_image().save_png("%s%d.png" % [shot_prefix, n])
			print("saved shot ", n)
		if shot_times.is_empty():
			get_tree().quit()
		return
	autotest_log_timer += dt
	if autotest_log_timer >= 5.0:
		autotest_log_timer = 0.0
		print("t=%.0fs  player %.0f km/h gear %d lap %d pos %d  y=%.2f" % [clock, player.speed_kmh(), player.gear, player.laps_done + 1, player.rank, player.global_position.y])
	var all_done := true
	for c in cars:
		if not c.finished:
			all_done = false
	if all_done or clock > 600.0:
		print("=== RESULTS (track %.0f m) ===" % track.length)
		var sorted: Array = cars.duplicate()
		sorted.sort_custom(func(a, b): return a.rank < b.rank)
		for c in sorted:
			print("%d. %-10s finished=%s total=%s best=%s" % [c.rank, c.driver_name, c.finished, Hud.fmt(c.finish_time), Hud.fmt(c.best_lap)])
		get_tree().quit()
