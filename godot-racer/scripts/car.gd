class_name Car
extends RigidBody3D
## Rear-wheel-drive sports car with a custom raycast vehicle model:
## spring/damper suspension + anti-roll bars, Pacejka "magic formula" tyres with a friction ellipse,
## wheel-spin integration, torque curve, 6-speed automatic gearbox, aero drag/downforce, ABS and TCS.
## Car space: -Z forward, +X right, +Y up. SI units.

const GRAVITY := 9.81
const AIR := 1.225
const LAT_B := 10.0
const LAT_C := 1.9
const LAT_E := 0.97
const LONG_B := 12.0
const LONG_C := 1.65
const LONG_E := 0.5
const TORQUE_RPM := [0.0, 1000.0, 2000.0, 3000.0, 4000.0, 5000.0, 6000.0, 7000.0, 7600.0, 8000.0]
const TORQUE_NM := [200.0, 260.0, 340.0, 420.0, 480.0, 520.0, 515.0, 480.0, 430.0, 0.0]

# ---- tuning ----
var mass_kg := 1450.0
var drag_area := 0.68
var lift_area := 0.9
var wheel_radius := 0.34
var wheel_inertia := 1.6
var tire_grip := 1.15
var rolling_resistance := 0.013
var susp_rest := 0.32
var spring_front := 58000.0
var spring_rear := 52000.0
var damper_bump := 4200.0
var damper_rebound := 5200.0
var arb_front := 26000.0
var arb_rear := 18000.0
var bump_stop := 300000.0
var max_steer := 34.0
var high_speed_steer := 7.0
var steer_speed := 110.0
var brake_front := 3000.0
var brake_rear := 1700.0
var handbrake_torque := 4000.0
var abs_enabled := true
var tcs_enabled := true
var idle_rpm := 900.0
var redline_rpm := 7600.0
var upshift_rpm := 7200.0
var downshift_rpm := 3400.0
var gear_ratios: Array[float] = [3.25, 2.2, 1.65, 1.3, 1.06, 0.87]
var reverse_ratio := 3.3
var final_drive := 3.6
var efficiency := 0.86
var shift_time := 0.18


class Wheel:
	var mount := Vector3.ZERO
	var front := false
	var driven := false
	var omega := 0.0
	var comp := 0.0
	var raw_comp := 0.0
	var prev_comp := 0.0
	var susp_len := 0.32
	var grounded := false
	var contact := Vector3.ZERO
	var normal := Vector3.UP
	var grip := 1.0
	var surface_drag := 0.0
	var slip_ratio := 0.0
	var slip_angle := 0.0
	var skid := 0.0
	var spin := 0.0
	var visual: Node3D
	var spinner: Node3D
	var mark_last := Vector3.ZERO
	var marking := false


var wheels: Array[Wheel] = []

# ---- race bookkeeping (driven by main.gd) ----
var track: Track
var skid_marks: SkidMarks
var is_player := false
var ai := false
var ai_skill := 0.95
var ai_lane := 0.0
var driver_name := "Driver"
var body_color := Color(0.7, 0.02, 0.02)
var input_locked := true
var track_index := -1
var laps_done := -1
var last_dist := 0.0
var passed_half := true
var lap_start := 0.0
var last_lap := 0.0
var best_lap := 0.0
var finished := false
var finish_order := 0
var finish_time := 0.0
var progress := 0.0
var rank := 1

# ---- driving state ----
var raw_throttle := 0.0
var raw_brake := 0.0
var raw_steer := 0.0
var handbrake := false
var throttle_cmd := 0.0
var brake_cmd := 0.0
var forward_speed := 0.0
var steer_angle := 0.0
var gear := 1
var shift_timer := 0.0
var reverse_timer := 0.0
var engine_rpm := 900.0
var wheel_rpm := 0.0
var drive_per_wheel := 0.0
var tcs_factor := 1.0
var tcs_active := false
var abs_active := false
var skid_amount := 0.0
var stuck_timer := 0.0
var flip_timer := 0.0
var first_frame := true
var pending_teleport := false
var teleport_xf := Transform3D()
var tail_material: StandardMaterial3D
var smoke: Array[CPUParticles3D] = []


func _ready() -> void:
	mass = mass_kg
	center_of_mass_mode = RigidBody3D.CENTER_OF_MASS_MODE_CUSTOM
	center_of_mass = Vector3(0, -0.22, -0.05)
	can_sleep = false
	continuous_cd = true
	linear_damp_mode = RigidBody3D.DAMP_MODE_REPLACE
	linear_damp = 0.0
	angular_damp_mode = RigidBody3D.DAMP_MODE_REPLACE
	angular_damp = 0.3
	var pm := PhysicsMaterial.new()
	pm.friction = 0.4
	pm.bounce = 0.05
	physics_material_override = pm

	var cs := CollisionShape3D.new()
	var box := BoxShape3D.new()
	box.size = Vector3(1.80, 0.60, 4.40)
	cs.shape = box
	add_child(cs)

	var body := CarBody.build(body_color)
	add_child(body.root)
	tail_material = body.tail_material

	var tire_mat := Geo.mat(Color(0.03, 0.03, 0.03), 0.9)
	var rim_mat := Geo.mat(Color(0.75, 0.75, 0.78), 0.2, 0.95)
	var spoke_mat := Geo.mat(Color(0.25, 0.25, 0.27), 0.3, 0.9)
	var caliper_mat := Geo.mat(Color(0.8, 0.08, 0.05), 0.4, 0.3)
	var mounts := [Vector3(-0.80, -0.06, -1.35), Vector3(0.80, -0.06, -1.35), Vector3(-0.80, -0.06, 1.30), Vector3(0.80, -0.06, 1.30)]
	for i in 4:
		var w := Wheel.new()
		w.mount = mounts[i]
		w.front = i < 2
		w.driven = not w.front
		w.susp_len = susp_rest
		w.visual = Node3D.new()
		w.visual.position = w.mount - Vector3(0, susp_rest, 0)
		add_child(w.visual)
		w.spinner = Node3D.new()
		w.visual.add_child(w.spinner)
		var tire := CylinderMesh.new()
		tire.top_radius = wheel_radius
		tire.bottom_radius = wheel_radius
		tire.height = 0.25
		tire.radial_segments = 28
		var tmi := Geo.mesh_node(tire, tire_mat)
		tmi.rotation.z = PI / 2
		w.spinner.add_child(tmi)
		var rim := CylinderMesh.new()
		rim.top_radius = 0.22
		rim.bottom_radius = 0.22
		rim.height = 0.255
		rim.radial_segments = 24
		var rmi := Geo.mesh_node(rim, rim_mat)
		rmi.rotation.z = PI / 2
		w.spinner.add_child(rmi)
		for k in 5:
			var spoke := Geo.box(Vector3(0.27, 0.40, 0.05), spoke_mat)
			spoke.rotation.x = k * TAU / 5.0
			w.spinner.add_child(spoke)
		var side := -1.0 if i % 2 == 0 else 1.0
		var caliper := Geo.box(Vector3(0.06, 0.14, 0.18), caliper_mat, Vector3(-side * 0.09, 0.12, 0.0))
		w.visual.add_child(caliper)
		wheels.append(w)
		if not w.front:
			smoke.append(_make_smoke(w.visual))


func _make_smoke(parent: Node3D) -> CPUParticles3D:
	var p := CPUParticles3D.new()
	p.amount = 32
	p.lifetime = 1.8
	p.emitting = false
	p.local_coords = false
	p.position = Vector3(0, -0.25, 0.1)
	var q := QuadMesh.new()
	q.size = Vector2(0.9, 0.9)
	var m := StandardMaterial3D.new()
	m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	m.shading_mode = BaseMaterial3D.SHADING_MODE_UNSHADED
	m.billboard_mode = BaseMaterial3D.BILLBOARD_PARTICLES
	m.vertex_color_use_as_albedo = true
	m.albedo_color = Color(0.9, 0.9, 0.9, 1.0)
	q.material = m
	p.mesh = q
	p.direction = Vector3(0, 1, 0)
	p.spread = 35.0
	p.initial_velocity_min = 0.4
	p.initial_velocity_max = 1.4
	p.gravity = Vector3(0, 0.5, 0)
	p.damping_min = 0.8
	p.damping_max = 1.5
	var curve := Curve.new()
	curve.add_point(Vector2(0, 0.6))
	curve.add_point(Vector2(1, 3.5))
	p.scale_amount_curve = curve
	var grad := Gradient.new()
	grad.set_color(0, Color(0.85, 0.85, 0.85, 0.35))
	grad.set_color(1, Color(0.9, 0.9, 0.9, 0.0))
	p.color_ramp = grad
	parent.add_child(p)
	return p


# ============================================================ per frame (physics tick)

func _physics_process(dt: float) -> void:
	if is_player and not ai:
		_gather_input()
	elif ai:
		_update_ai(dt)
	_update_gear_selection(dt)
	_update_steering(dt)
	_update_gearbox(dt)
	_update_drivetrain(dt)
	_update_visuals(dt)
	_update_recovery(dt)


func _gather_input() -> void:
	raw_throttle = Input.get_action_strength("accelerate")
	raw_brake = Input.get_action_strength("brake")
	raw_steer = clampf(Input.get_action_strength("steer_right") - Input.get_action_strength("steer_left"), -1.0, 1.0)
	handbrake = Input.is_action_pressed("handbrake")
	if Input.is_action_just_pressed("reset_car") and not input_locked:
		reset_to_track()
	if Input.is_action_just_pressed("toggle_tcs"):
		tcs_enabled = not tcs_enabled


static func _heading(d: Vector3) -> float:
	return atan2(d.x, -d.z)


func _update_ai(dt: float) -> void:
	if track == null:
		return
	track_index = track.closest_index(global_position, track_index)
	var dist := track.distance_at(global_position, track_index)
	var speed := maxf(forward_speed, 0.0)

	# steering: pure pursuit towards a look-ahead point on the racing line
	var look := clampf(speed * 0.55, 9.0, 40.0)
	var target := track.pos_at(dist + look) + track.right_at(dist + look) * ai_lane
	var local := global_transform.affine_inverse() * target
	var angle := rad_to_deg(atan2(local.x, -local.z))
	raw_steer = clampf(angle / maxf(_current_max_steer(), 1.0), -1.0, 1.0)

	# speed planning: corner speed from curvature, then braking distance
	var lat_acc := 9.5 * ai_skill
	var decel := 8.0 * ai_skill
	var allowed := 90.0
	var ahead := 0.0
	while ahead <= 200.0:
		var d := dist + ahead
		var h1 := _heading(track.dir_at(d - 10.0))
		var h2 := _heading(track.dir_at(d + 10.0))
		var curvature := absf(angle_difference(h1, h2)) / 20.0
		var corner := sqrt(lat_acc / curvature) if curvature > 0.0001 else 90.0
		allowed = minf(allowed, sqrt(corner * corner + 2.0 * decel * maxf(ahead - 5.0, 0.0)))
		ahead += 10.0

	if speed < allowed - 0.5:
		raw_throttle = 1.0 - 0.3 * absf(raw_steer)
		raw_brake = 0.0
	elif speed > allowed + 1.5:
		raw_throttle = 0.0
		raw_brake = clampf((speed - allowed) / 6.0, 0.2, 1.0)
	else:
		raw_throttle = 0.35
		raw_brake = 0.0
	handbrake = false

	if not input_locked and speed < 1.5:
		stuck_timer += dt
	else:
		stuck_timer = 0.0
	if stuck_timer > 3.0:
		reset_to_track()


func _update_gear_selection(dt: float) -> void:
	if input_locked:
		throttle_cmd = 0.0
		brake_cmd = 1.0
		handbrake = false
		gear = maxi(gear, 1)
		return
	# holding brake at a standstill engages reverse
	if gear >= 1:
		if raw_brake > 0.1 and raw_throttle < 0.1 and forward_speed < 0.5:
			reverse_timer += dt
		else:
			reverse_timer = 0.0
		if reverse_timer > 0.35:
			gear = -1
			reverse_timer = 0.0
	elif raw_throttle > 0.1 and forward_speed > -0.5:
		gear = 1
	if gear == -1:
		throttle_cmd = raw_brake
		brake_cmd = raw_throttle
	else:
		throttle_cmd = raw_throttle
		brake_cmd = raw_brake


func _current_max_steer() -> float:
	return lerpf(max_steer, high_speed_steer, clampf(absf(forward_speed) / 45.0, 0.0, 1.0))


func _update_steering(dt: float) -> void:
	steer_angle = move_toward(steer_angle, raw_steer * _current_max_steer(), steer_speed * dt)


func _update_gearbox(dt: float) -> void:
	if shift_timer > 0.0:
		shift_timer -= dt
		return
	if gear < 1:
		return
	if wheel_rpm > upshift_rpm and gear < gear_ratios.size():
		gear += 1
		shift_timer = shift_time
	elif gear > 1:
		var lower := wheel_rpm * gear_ratios[gear - 2] / gear_ratios[gear - 1]
		if wheel_rpm < downshift_rpm and lower < upshift_rpm - 700.0:
			gear -= 1
			shift_timer = shift_time * 0.6


func _torque_at(rpm: float) -> float:
	if rpm <= TORQUE_RPM[0]:
		return TORQUE_NM[0]
	for i in range(1, TORQUE_RPM.size()):
		if rpm <= TORQUE_RPM[i]:
			var a: float = (rpm - TORQUE_RPM[i - 1]) / (TORQUE_RPM[i] - TORQUE_RPM[i - 1])
			return lerpf(TORQUE_NM[i - 1], TORQUE_NM[i], a)
	return 0.0


func _update_drivetrain(dt: float) -> void:
	var omega := 0.0
	var n := 0
	for w in wheels:
		if w.driven:
			omega += w.omega
			n += 1
	n = maxi(n, 1)
	omega /= n
	var ratio := -reverse_ratio if gear == -1 else gear_ratios[clampi(gear, 1, gear_ratios.size()) - 1]
	var total := ratio * final_drive
	wheel_rpm = maxf(0.0, omega * total * 60.0 / TAU)
	# clutch slip at launch keeps the engine in its torque band
	var launch := lerpf(idle_rpm, 3500.0, throttle_cmd)
	var target := clampf(maxf(wheel_rpm, launch), idle_rpm, redline_rpm + 300.0)
	engine_rpm = lerpf(engine_rpm, target, 1.0 - exp(-15.0 * dt))
	var torque := 0.0
	if throttle_cmd > 0.02 and wheel_rpm < redline_rpm:
		torque = _torque_at(engine_rpm) * throttle_cmd * tcs_factor
	elif wheel_rpm > idle_rpm:
		torque = -(20.0 + 60.0 * wheel_rpm / redline_rpm)  # engine braking
	if shift_timer > 0.0:
		torque = 0.0
	drive_per_wheel = torque * total * efficiency / n


static func _mf(x: float, b: float, c: float, e: float) -> float:
	var bx := b * x
	return sin(c * atan(bx - e * (bx - atan(bx))))


static func _brake(omega: float, torque: float, h: float, inertia: float) -> float:
	var d := torque / inertia * h
	if absf(omega) <= d:
		return 0.0
	return omega - signf(omega) * d


# ============================================================ physics step

func _integrate_forces(state: PhysicsDirectBodyState3D) -> void:
	if pending_teleport:
		pending_teleport = false
		state.transform = teleport_xf
		state.linear_velocity = Vector3.ZERO
		state.angular_velocity = Vector3.ZERO
		reset_physics_interpolation()
		return

	var dt := state.step
	var xf := state.transform
	var up := xf.basis.y
	var fwd := -xf.basis.z
	var lv := state.linear_velocity
	var av := state.angular_velocity
	var com := xf.origin + state.center_of_mass
	forward_speed = lv.dot(fwd)

	var space := state.get_space_state()
	var exclude: Array[RID] = [get_rid()]
	for w in wheels:
		var mount := xf * w.mount
		var q := PhysicsRayQueryParameters3D.create(mount, mount - up * (susp_rest + wheel_radius))
		q.exclude = exclude
		var hit := space.intersect_ray(q)
		w.prev_comp = w.comp
		if not hit.is_empty():
			w.grounded = true
			var hp: Vector3 = hit.position
			w.raw_comp = susp_rest + wheel_radius - mount.distance_to(hp)
			w.comp = clampf(w.raw_comp, 0.0, susp_rest)
			w.contact = hp
			w.normal = hit.normal
			var col: Object = hit.collider
			var off := col is Node and (col as Node).is_in_group("offroad")
			w.grip = 0.6 if off else 1.0
			w.surface_drag = 0.06 if off else 0.0
		else:
			w.grounded = false
			w.raw_comp = 0.0
			w.comp = 0.0
		if first_frame:
			w.prev_comp = w.comp
		w.susp_len = susp_rest - w.comp
	first_frame = false

	var max_skid := 0.0
	var driven_slip := 0.0
	var any_abs := false
	for i in 4:
		var w := wheels[i]
		var other := wheels[i ^ 1]
		var drive_t := drive_per_wheel if w.driven else 0.0
		var hb := handbrake and not w.front
		var brake_t := brake_cmd * (brake_front if w.front else brake_rear)
		if hb:
			brake_t += handbrake_torque
		w.skid = 0.0

		if not w.grounded:
			w.slip_ratio = 0.0
			w.slip_angle = 0.0
			w.omega += drive_t / wheel_inertia * dt
			w.omega = _brake(w.omega, brake_t, dt, wheel_inertia)
			w.omega = clampf(w.omega * maxf(0.0, 1.0 - 0.3 * dt), -400.0, 400.0)
			continue

		# suspension
		var k := spring_front if w.front else spring_rear
		var arb := arb_front if w.front else arb_rear
		var cv := (w.comp - w.prev_comp) / dt
		var fs := k * w.comp + (damper_bump if cv > 0.0 else damper_rebound) * cv + arb * (w.comp - other.comp)
		if w.raw_comp > susp_rest:
			fs += bump_stop * (w.raw_comp - susp_rest)
		fs = maxf(fs, 0.0)

		# tyre frame on the contact patch
		var n := w.normal
		var steer_fwd := fwd.rotated(up, -deg_to_rad(steer_angle)) if w.front else fwd
		var tf := (steer_fwd - n * steer_fwd.dot(n)).normalized()
		var tr := tf.cross(n)
		var vel := lv + av.cross(w.contact - com)
		var v_long := vel.dot(tf)
		var v_lat := vel.dot(tr)
		var planar := sqrt(v_long * v_long + v_lat * v_lat)
		var fz := minf(fs, mass_kg * GRAVITY * 1.5)
		var fmax := fz * tire_grip * w.grip

		# lateral: Pacejka at speed, static friction model near standstill
		var alpha := atan2(v_lat, maxf(absf(v_long), 0.5))
		w.slip_angle = alpha
		var fy_tire := -fmax * _mf(alpha, LAT_B, LAT_C, LAT_E)
		var fy_static := clampf(-v_lat * (fz / GRAVITY) / dt * 0.5, -fmax, fmax)
		var fy := lerpf(fy_static, fy_tire, clampf((planar - 1.0) / 4.0, 0.0, 1.0))

		# longitudinal: integrate wheel spin with enough sub-steps to stay stable
		var denom := maxf(absf(v_long), 4.0)
		var stiff := fmax * LONG_B * LONG_C * wheel_radius * wheel_radius / denom
		var steps := clampi(ceili(dt * stiff / wheel_inertia * 1.5), 2, 200)
		var h := dt / steps
		var fx_sum := 0.0
		var slip := 0.0
		for s in steps:
			slip = (w.omega * wheel_radius - v_long) / denom
			var fx_s := fmax * _mf(slip, LONG_B, LONG_C, LONG_E)
			w.omega += (drive_t - fx_s * wheel_radius) / wheel_inertia * h
			var bt := brake_t
			if abs_enabled and not hb and brake_cmd > 0.0 and slip < -0.12 and absf(v_long) > 2.0:
				bt *= 0.3
				any_abs = true
			w.omega = _brake(w.omega, bt, h, wheel_inertia)
			fx_sum += fx_s
		var fx := fx_sum / steps
		w.slip_ratio = slip
		fx -= clampf(v_long * 2.0, -1.0, 1.0) * fz * (rolling_resistance + w.surface_drag)

		# friction ellipse (combined slip)
		var ft := sqrt(fx * fx + fy * fy)
		if ft > fmax and ft > 0.0001:
			fx *= fmax / ft
			fy *= fmax / ft

		state.apply_force(up * fs + tf * fx + tr * fy, w.contact - xf.origin)

		if w.driven:
			driven_slip = maxf(driven_slip, slip)
		if planar > 3.0:
			var lat_skid := clampf((absf(alpha) - 0.14) / 0.25, 0.0, 1.0)
			var long_skid := clampf((absf(slip) - 0.2) / 0.4, 0.0, 1.0)
			w.skid = maxf(lat_skid, long_skid)
			max_skid = maxf(max_skid, w.skid)
	skid_amount = max_skid
	abs_active = any_abs

	# traction control
	if tcs_enabled and throttle_cmd > 0.1 and driven_slip > 0.16:
		tcs_factor = maxf(0.15, tcs_factor - 6.0 * dt)
	else:
		tcs_factor = minf(1.0, tcs_factor + 2.5 * dt)
	if not tcs_enabled:
		tcs_factor = 1.0
	tcs_active = tcs_factor < 0.95

	# aerodynamics
	var speed := lv.length()
	var drag := -lv * speed * 0.5 * AIR * drag_area
	var down := 0.5 * AIR * lift_area * forward_speed * forward_speed
	state.apply_central_force(drag - up * down)


# ============================================================ visuals / recovery

func _update_visuals(dt: float) -> void:
	for w in wheels:
		w.spin = fmod(w.spin + w.omega * dt, TAU)
		w.visual.position = w.mount - Vector3(0, w.susp_len, 0)
		if w.front:
			w.visual.basis = Basis(Vector3.UP, -deg_to_rad(steer_angle))
		w.spinner.basis = Basis(Vector3.RIGHT, -w.spin)
		# skid marks
		if skid_marks and w.grounded and w.skid > 0.35:
			if not w.marking:
				w.mark_last = w.contact
				w.marking = true
			elif w.mark_last.distance_to(w.contact) > 0.3:
				skid_marks.add_mark(w.mark_last, w.contact, w.normal, w.skid)
				w.mark_last = w.contact
		else:
			w.marking = false
	for i in smoke.size():
		smoke[i].emitting = wheels[2 + i].grounded and wheels[2 + i].skid > 0.45
	if tail_material:
		var braking := brake_cmd > 0.05 and not input_locked
		tail_material.emission_energy_multiplier = 6.0 if braking else 1.0


func _update_recovery(dt: float) -> void:
	if global_transform.basis.y.y < 0.3:
		flip_timer += dt
	else:
		flip_timer = 0.0
	if flip_timer > 2.5:
		reset_to_track()


func place(xf: Transform3D) -> void:
	teleport_xf = xf
	pending_teleport = true
	global_transform = xf
	linear_velocity = Vector3.ZERO
	angular_velocity = Vector3.ZERO
	for w in wheels:
		w.omega = 0.0
		w.comp = 0.0
		w.prev_comp = 0.0
		w.marking = false
	first_frame = true
	steer_angle = 0.0
	gear = 1
	shift_timer = 0.0
	engine_rpm = idle_rpm
	stuck_timer = 0.0
	flip_timer = 0.0
	track_index = -1
	reset_physics_interpolation()


func reset_to_track() -> void:
	if track == null:
		return
	var i := track.closest_index(global_position, -1)
	var d := track.distance_at(global_position, i)
	var p := track.pos_at(d) + track.right_at(d) * (ai_lane if ai else 0.0) + Vector3.UP * 0.9
	place(Transform3D(Basis.looking_at(track.dir_at(d), Vector3.UP), p))


func speed_kmh() -> float:
	return absf(forward_speed) * 3.6
