class_name Track
extends Node3D
## ~3 km closed circuit generated at runtime. Distances in metres along the centre line.

const CONTROL := [
	Vector2(0, 0), Vector2(300, 0), Vector2(420, 40), Vector2(470, 150), Vector2(430, 260), Vector2(330, 300),
	Vector2(250, 380), Vector2(260, 500), Vector2(360, 560), Vector2(480, 540), Vector2(560, 600), Vector2(560, 720),
	Vector2(450, 780), Vector2(250, 760), Vector2(80, 700), Vector2(-60, 600), Vector2(-120, 450), Vector2(-80, 300),
	Vector2(-150, 180), Vector2(-140, 60)
]
const HALF := 7.0        # half road width
const CURB := 1.5
const WALL_OFFSET := 10.0
const WALL_HEIGHT := 1.0
const TARGET_STEP := 2.0

var pts := PackedVector3Array()
var dirs := PackedVector3Array()
var rights := PackedVector3Array()
var length := 0.0
var step := 2.0
var count := 0


func build(mobile: bool) -> void:
	_sample_centre_line()
	_build_surfaces(mobile)
	_build_scenery(mobile)


# ------------------------------------------------------------ centre line

static func _catmull(p0: Vector3, p1: Vector3, p2: Vector3, p3: Vector3, t: float) -> Vector3:
	# centripetal Catmull-Rom (no cusps or self-intersections)
	var t0 := 0.0
	var t1 := t0 + sqrt(p0.distance_to(p1))
	var t2 := t1 + sqrt(p1.distance_to(p2))
	var t3 := t2 + sqrt(p2.distance_to(p3))
	var tt := lerpf(t1, t2, t)
	var a1 := p0 * (t1 - tt) / (t1 - t0) + p1 * (tt - t0) / (t1 - t0)
	var a2 := p1 * (t2 - tt) / (t2 - t1) + p2 * (tt - t1) / (t2 - t1)
	var a3 := p2 * (t3 - tt) / (t3 - t2) + p3 * (tt - t2) / (t3 - t2)
	var b1 := a1 * (t2 - tt) / (t2 - t0) + a2 * (tt - t0) / (t2 - t0)
	var b2 := a2 * (t3 - tt) / (t3 - t1) + a3 * (tt - t1) / (t3 - t1)
	return b1 * (t2 - tt) / (t2 - t1) + b2 * (tt - t1) / (t2 - t1)


func _sample_centre_line() -> void:
	var cp: Array[Vector3] = []
	for p in CONTROL:
		cp.append(Vector3(p.x, 0.0, p.y))
	var n := cp.size()
	var dense := PackedVector3Array()
	for i in n:
		var p0 := cp[(i - 1 + n) % n]
		var p1 := cp[i]
		var p2 := cp[(i + 1) % n]
		var p3 := cp[(i + 2) % n]
		for k in 120:
			dense.append(_catmull(p0, p1, p2, p3, k / 120.0))
	dense.append(dense[0])
	var total := 0.0
	var cum := PackedFloat32Array([0.0])
	for i in range(1, dense.size()):
		total += dense[i].distance_to(dense[i - 1])
		cum.append(total)
	length = total
	count = int(round(length / TARGET_STEP))
	step = length / count
	pts.resize(count)
	var j := 0
	for i in count:
		var d := i * step
		while cum[j + 1] < d:
			j += 1
		var t := (d - cum[j]) / maxf(cum[j + 1] - cum[j], 0.0001)
		pts[i] = dense[j].lerp(dense[j + 1], t)
	dirs.resize(count)
	rights.resize(count)
	for i in count:
		var d := (pts[(i + 1) % count] - pts[(i - 1 + count) % count]).normalized()
		dirs[i] = d
		rights[i] = d.cross(Vector3.UP).normalized()


func wrap_d(d: float) -> float:
	return fposmod(d, length)


func _idx(d: float) -> Array:
	var w := wrap_d(d) / step
	var i := int(w) % count
	return [i, (i + 1) % count, w - floor(w)]


func pos_at(d: float) -> Vector3:
	var r := _idx(d)
	return pts[r[0]].lerp(pts[r[1]], r[2])


func dir_at(d: float) -> Vector3:
	var r := _idx(d)
	return dirs[r[0]].lerp(dirs[r[1]], r[2]).normalized()


func right_at(d: float) -> Vector3:
	return dir_at(d).cross(Vector3.UP).normalized()


## Index of the closest centre-line sample. Pass the previous result as hint for a fast local search.
func closest_index(p: Vector3, hint := -1) -> int:
	var best := 0
	var best_d := INF
	if hint < 0:
		for i in count:
			var dd := Vector2(pts[i].x - p.x, pts[i].z - p.z).length_squared()
			if dd < best_d:
				best_d = dd
				best = i
	else:
		for k in range(-40, 41):
			var i := (hint + k + count) % count
			var dd := Vector2(pts[i].x - p.x, pts[i].z - p.z).length_squared()
			if dd < best_d:
				best_d = dd
				best = i
		if best_d > 900.0:  # lost (e.g. after a teleport): do a full search
			return closest_index(p, -1)
	return best


func distance_at(p: Vector3, index: int) -> float:
	var along := (p - pts[index]).dot(dirs[index])
	return wrap_d(index * step + along)


func grid_transform(slot: int) -> Transform3D:
	var row := slot / 2
	var col := slot % 2
	var d := wrap_d(length - 12.0 - row * 10.0 - col * 4.5)
	var p := pos_at(d) + right_at(d) * (-3.2 if col == 0 else 3.2) + Vector3.UP * 0.75
	return Transform3D(Basis.looking_at(dir_at(d), Vector3.UP), p)


# ------------------------------------------------------------ meshes

func _p(i: int, off: float, y: float) -> Vector3:
	var k := i % count
	return pts[k] + rights[k] * off + Vector3(0, y, 0)


func _add_surface(mesh: ArrayMesh, material: Material, collide: bool, offroad: bool) -> void:
	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	mi.material_override = material
	add_child(mi)
	if collide:
		var body := StaticBody3D.new()
		var cs := CollisionShape3D.new()
		var shape := mesh.create_trimesh_shape()
		shape.backface_collision = true
		cs.shape = shape
		body.add_child(cs)
		if offroad:
			body.add_to_group("offroad")
		add_child(body)


func _build_surfaces(mobile: bool) -> void:
	var up := Vector3.UP

	var asphalt := Geo.new_st()
	var lines := Geo.new_st()
	var curbs := Geo.new_st()
	var runoff := Geo.new_st()
	var walls := Geo.new_st()

	for i in count:
		var v0 := i * step / 4.0
		var v1 := (i + 1) * step / 4.0
		Geo.quad(asphalt, _p(i, -HALF, 0.05), _p(i, HALF, 0.05), _p(i + 1, HALF, 0.05), _p(i + 1, -HALF, 0.05), up,
			Vector2(0, v0), Vector2(3.5, v0), Vector2(3.5, v1), Vector2(0, v1))
		if (i / 2) % 2 == 0:
			Geo.quad_c(lines, _p(i, -0.12, 0.06), _p(i, 0.12, 0.06), _p(i + 1, 0.12, 0.06), _p(i + 1, -0.12, 0.06), up, Color.WHITE)
		for s: float in [-1.0, 1.0]:
			Geo.quad_c(lines, _p(i, s * (HALF - 0.6), 0.06), _p(i, s * (HALF - 0.4), 0.06), _p(i + 1, s * (HALF - 0.4), 0.06), _p(i + 1, s * (HALF - 0.6), 0.06), up, Color.WHITE)
			var cc := Color(0.75, 0.03, 0.03) if (i / 1) % 2 == 0 else Color(0.9, 0.9, 0.9)
			# curb: slightly raised outer lip
			Geo.quad_c(curbs, _p(i, s * HALF, 0.06), _p(i, s * (HALF + CURB), 0.09), _p(i + 1, s * (HALF + CURB), 0.09), _p(i + 1, s * HALF, 0.06), up, cc)
			var rin := s * (HALF + CURB)
			var rout := s * (HALF + WALL_OFFSET)
			Geo.quad(runoff, _p(i, rin, 0.03), _p(i, rout, 0.03), _p(i + 1, rout, 0.03), _p(i + 1, rin, 0.03), up,
				Vector2(rin / 4.0, v0), Vector2(rout / 4.0, v0), Vector2(rout / 4.0, v1), Vector2(rin / 4.0, v1))
			# concrete wall: inner face, top, outer face
			var inward: Vector3 = -rights[i] * s
			var wi := rout
			var wo := s * (HALF + WALL_OFFSET + 0.5)
			Geo.quad(walls, _p(i, wi, 0), _p(i + 1, wi, 0), _p(i + 1, wi, WALL_HEIGHT), _p(i, wi, WALL_HEIGHT), inward,
				Vector2(v0, 0), Vector2(v1, 0), Vector2(v1, 0.25), Vector2(v0, 0.25))
			Geo.quad(walls, _p(i, wi, WALL_HEIGHT), _p(i + 1, wi, WALL_HEIGHT), _p(i + 1, wo, WALL_HEIGHT), _p(i, wo, WALL_HEIGHT), up)
			Geo.quad(walls, _p(i, wo, 0), _p(i + 1, wo, 0), _p(i + 1, wo, WALL_HEIGHT), _p(i, wo, WALL_HEIGHT), -inward,
				Vector2(v0, 0), Vector2(v1, 0), Vector2(v1, 0.25), Vector2(v0, 0.25))

	# chequered start/finish line
	var cols := 14
	var cw := 2.0 * HALF / cols
	for row in 3:
		for col in cols:
			if (row + col) % 2 != 0:
				continue
			var o := pts[0] + rights[0] * (-HALF + col * cw) + dirs[0] * (row * 0.5) + Vector3(0, 0.065, 0)
			Geo.quad_c(lines, o, o + rights[0] * cw, o + rights[0] * cw + dirs[0] * 0.5, o + dirs[0] * 0.5, up, Color.WHITE)

	asphalt.generate_tangents()
	var asphalt_mat := Geo.pbr("asphalt_track", Color(0.82, 0.82, 0.84))
	_add_surface(asphalt.commit(), asphalt_mat, true, false)

	var line_mat := Geo.mat(Color(0.85, 0.85, 0.85), 0.7)
	line_mat.vertex_color_use_as_albedo = true
	_add_surface(lines.commit(), line_mat, false, false)

	var curb_mat := Geo.mat(Color.WHITE, 0.55)
	curb_mat.vertex_color_use_as_albedo = true
	_add_surface(curbs.commit(), curb_mat, true, false)

	runoff.generate_tangents()
	var gravel := Geo.pbr("gravelly_sand", Color(0.95, 0.9, 0.85))
	_add_surface(runoff.commit(), gravel, true, true)

	walls.generate_tangents()
	var concrete := Geo.pbr("rough_concrete")
	_add_surface(walls.commit(), concrete, true, false)

	# Grass ground (world triplanar texture) + collision
	var plane := PlaneMesh.new()
	plane.size = Vector2(6000, 6000)
	var grass := Geo.pbr("leafy_grass", Color(0.85, 0.92, 0.8))
	grass.uv1_triplanar = true
	grass.uv1_world_triplanar = true
	grass.uv1_scale = Vector3(0.3, 0.3, 0.3)
	# large-scale colour variation so the 3 m texture tile does not read as a pattern
	grass.detail_enabled = true
	grass.detail_blend_mode = BaseMaterial3D.BLEND_MODE_MUL
	grass.detail_uv_layer = BaseMaterial3D.DETAIL_UV_2
	grass.uv2_triplanar = true
	grass.uv2_world_triplanar = true
	grass.uv2_scale = Vector3(0.004, 0.004, 0.004)
	grass.detail_albedo = Geo.noise_tex(0.9, Color(0.62, 0.6, 0.5), Color(1, 1, 1), false, 256, 11)
	var ground := MeshInstance3D.new()
	ground.mesh = plane
	ground.material_override = grass
	ground.position = Vector3(200, 0, 390)
	add_child(ground)
	var gbody := StaticBody3D.new()
	var gcs := CollisionShape3D.new()
	var gbox := BoxShape3D.new()
	gbox.size = Vector3(6000, 1, 6000)
	gcs.shape = gbox
	gcs.position = Vector3(200, -0.5, 390)
	gbody.add_child(gcs)
	gbody.add_to_group("offroad")
	add_child(gbody)


# ------------------------------------------------------------ scenery

func _build_scenery(mobile: bool) -> void:
	_build_trees(mobile)
	_build_horizon()
	_build_tyre_walls()
	_build_rocks_and_shrubs(mobile)

	# Grandstands on the left of the main straight, gantry over the start line
	var stand_mat := Geo.pbr("rough_concrete", Color(0.8, 0.8, 0.82))
	stand_mat.uv1_triplanar = true
	stand_mat.uv1_world_triplanar = true
	stand_mat.uv1_scale = Vector3(0.25, 0.25, 0.25)
	var roof_mat := Geo.mat(Color(0.12, 0.2, 0.45), 0.5, 0.3)
	for d: float in [30.0, 60.0, 90.0, 120.0]:
		var c := pos_at(d)
		var basis := Basis.looking_at(dir_at(d), Vector3.UP)
		for tier in 5:
			var out := HALF + WALL_OFFSET + 6.0 + tier * 2.0
			var h := 1.0 + tier * 1.2
			var b := Geo.box(Vector3(2.0, h, 28.0), stand_mat)
			b.transform = Transform3D(basis, c - right_at(d) * out + Vector3(0, h * 0.5, 0))
			add_child(b)
		var roof := Geo.box(Vector3(12.0, 0.3, 29.0), roof_mat)
		roof.transform = Transform3D(basis, c - right_at(d) * (HALF + WALL_OFFSET + 10.0) + Vector3(0, 8.5, 0))
		add_child(roof)
	var gb := Basis.looking_at(dirs[0], Vector3.UP)
	var span := HALF + 3.0
	var gantry_mat := Geo.mat(Color(0.15, 0.15, 0.17), 0.4, 0.6)
	for s: float in [-1.0, 1.0]:
		var post := Geo.box(Vector3(0.6, 7.0, 0.6), gantry_mat)
		post.transform = Transform3D(gb, pts[0] + rights[0] * span * s + Vector3(0, 3.5, 0))
		add_child(post)
	var beam := Geo.box(Vector3(span * 2.0 + 0.6, 1.2, 1.0), gantry_mat)
	beam.transform = Transform3D(gb, pts[0] + Vector3(0, 6.8, 0))
	add_child(beam)


func _near_track(p: Vector3, clear: float) -> bool:
	for i in range(0, count, 3):
		if Vector2(pts[i].x - p.x, pts[i].z - p.z).length_squared() < clear * clear:
			return true
	return false


## Trees: side-on impostors baked from Poly Haven models (tools/bake_trees.gd), drawn as Y-axis billboards.
func _build_trees(mobile: bool) -> void:
	# [texture, min height, max height, share]
	var kinds := [["jacaranda", 11.0, 19.0, 0.45], ["fir_0", 9.0, 14.0, 0.25], ["fir_1", 6.5, 10.0, 0.18], ["fir_2", 4.5, 7.0, 0.12]]
	var rng := RandomNumberGenerator.new()
	rng.seed = 1337
	var xfs: Array = [[], [], [], []]
	var clear := HALF + WALL_OFFSET + 7.0
	var target := 1400 if mobile else 3200
	var placed := 0
	var tries := 0
	while placed < target and tries < target * 6:
		tries += 1
		var p := Vector3(rng.randf_range(-420, 880), 0, rng.randf_range(-320, 1100))
		if _near_track(p, clear):
			continue
		# clumps: thin out trees where a low-frequency pattern says "meadow"
		if sin(p.x * 0.013) * cos(p.z * 0.011) + sin((p.x + p.z) * 0.004) < -0.35 and rng.randf() < 0.85:
			continue
		var r := rng.randf()
		var k := 0
		var acc := 0.0
		for j in kinds.size():
			acc += kinds[j][3]
			if r <= acc:
				k = j
				break
		var h := rng.randf_range(kinds[k][1], kinds[k][2])
		var w := h * (1.0 + rng.randf_range(-0.12, 0.12))
		(xfs[k] as Array).append(Transform3D(Basis().scaled(Vector3(w, h, w)), p - Vector3(0, 0.15, 0)))
		placed += 1
	for j in kinds.size():
		var tex: Texture2D = load("res://assets/trees/%s.png" % kinds[j][0])
		var quad := QuadMesh.new()
		quad.size = Vector2(float(tex.get_width()) / tex.get_height(), 1.0)
		quad.center_offset = Vector3(0, 0.5, 0)
		var m := StandardMaterial3D.new()
		m.albedo_texture = tex
		m.albedo_color = Color(0.92, 0.95, 0.9)
		m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA_SCISSOR
		m.alpha_scissor_threshold = 0.45
		m.alpha_antialiasing_mode = BaseMaterial3D.ALPHA_ANTIALIASING_ALPHA_TO_COVERAGE
		m.billboard_mode = BaseMaterial3D.BILLBOARD_FIXED_Y
		m.billboard_keep_scale = true
		m.cull_mode = BaseMaterial3D.CULL_DISABLED
		m.roughness = 1.0
		m.backlight_enabled = true
		m.backlight = Color(0.25, 0.3, 0.15)
		m.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS_ANISOTROPIC
		var arr: Array[Transform3D] = []
		arr.assign(xfs[j])
		var mmi := _multimesh(quad, m, arr)
		mmi.visibility_range_end = 900.0 if mobile else 1600.0


## Rolling hills ring on the horizon, noise heightfield coloured from meadow green to rock.
func _build_horizon() -> void:
	var noise := FastNoiseLite.new()
	noise.seed = 99
	noise.frequency = 0.0016
	noise.fractal_octaves = 5
	var centre := Vector3(200, 0, 390)
	var seg := 288
	var rings: Array[float] = [900.0, 1100.0, 1350.0, 1650.0, 2000.0, 2400.0, 2850.0]
	var grid := []
	for ri in rings.size():
		var row := []
		var env := smoothstep(rings[0], 2100.0, rings[ri])
		for k in seg:
			var a := TAU * k / seg
			var p := centre + Vector3(cos(a), 0, sin(a)) * rings[ri]
			var n := noise.get_noise_2d(p.x, p.z) * 0.5 + 0.5
			p.y = -4.0 + env * (60.0 + 360.0 * n * n)
			row.append(p)
		grid.append(row)
	var st := Geo.new_st()
	for ri in rings.size() - 1:
		for k in seg:
			var k2 := (k + 1) % seg
			var a: Vector3 = grid[ri][k]
			var b: Vector3 = grid[ri][k2]
			var c: Vector3 = grid[ri + 1][k2]
			var d: Vector3 = grid[ri + 1][k]
			for v: Vector3 in [a, b, c, a, c, d]:
				var t := clampf((v.y - 40.0) / 280.0, 0.0, 1.0)
				st.set_color(Color(0.16, 0.24, 0.09).lerp(Color(0.33, 0.33, 0.3), t))
				st.add_vertex(v)
	st.generate_normals()
	var mesh := st.commit()
	var m := Geo.mat(Color.WHITE, 1.0)
	m.vertex_color_use_as_albedo = true
	m.cull_mode = BaseMaterial3D.CULL_DISABLED
	var mi := Geo.mesh_node(mesh, m)
	mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
	add_child(mi)


## Stacked tyre barriers (Poly Haven "old_tyre", CC0) on the outside of every real corner.
func _build_tyre_walls() -> void:
	var tyre: Array = Geo.model_meshes("res://assets/models/old_tyre/old_tyre_1k.gltf")[0]
	var xfs: Array[Transform3D] = []
	var body := StaticBody3D.new()
	add_child(body)
	var lay := Basis(Vector3.RIGHT, PI / 2)  # lie flat
	var off := HALF + WALL_OFFSET - 0.32
	var i := 0
	while i < count:
		var a := dirs[(i - 6 + count) % count]
		var b := dirs[(i + 6) % count]
		var turn := a.cross(b).y
		if absf(turn) < 0.16:
			i += 1
			continue
		var s := 1.0 if turn > 0.0 else -1.0  # outside of the corner
		var p := _p(i, s * off, 0.0)
		var basis := Basis.looking_at(dirs[i], Vector3.UP)
		for row in 2:
			for lvl in 4:
				var o := p + dirs[i] * (row * 0.6 - 0.3) + Vector3(0, 0.083 + lvl * 0.165, 0)
				xfs.append(Transform3D(basis * lay.rotated(Vector3.UP, i * 1.3 + lvl), o))
		var cs := CollisionShape3D.new()
		var box := BoxShape3D.new()
		box.size = Vector3(0.62, 0.7, 1.25)
		cs.shape = box
		cs.transform = Transform3D(basis, p + Vector3(0, 0.35, 0))
		body.add_child(cs)
		i += 1  # one 1.2 m pair of stacks per 2 m sample
	var mmi := _multimesh(tyre[0], null, xfs)
	mmi.visibility_range_end = 450.0


## Mossy rocks and shrubs (Poly Haven, CC0) scattered beyond the walls.
func _build_rocks_and_shrubs(mobile: bool) -> void:
	var rng := RandomNumberGenerator.new()
	rng.seed = 4242
	var rocks := Geo.model_meshes("res://assets/models/rock_moss_set_01/rock_moss_set_01_1k.gltf")
	var per_rock: Array = []
	for r in rocks:
		per_rock.append([] as Array[Transform3D])
	for k in (90 if mobile else 220):
		var p := Vector3(rng.randf_range(-350, 800), 0, rng.randf_range(-250, 1030))
		if _near_track(p, HALF + WALL_OFFSET + 3.0):
			continue
		var sc := rng.randf_range(0.4, 2.2)
		var j := rng.randi() % rocks.size()
		(per_rock[j] as Array).append(Transform3D(Basis(Vector3.UP, rng.randf() * TAU).scaled(Vector3(sc, sc, sc)), p - Vector3(0, 0.2 * sc, 0)))
	for j in rocks.size():
		var mmi := _multimesh(rocks[j][0], null, per_rock[j])
		mmi.visibility_range_end = 600.0

	var shrubs := Geo.model_meshes("res://assets/models/shrub_03/shrub_03_1k.gltf")
	var per_shrub: Array = []
	for r in shrubs:
		per_shrub.append([] as Array[Transform3D])
	var n := 0
	var tries := 0
	var target := 600 if mobile else 1800
	while n < target and tries < target * 4:
		tries += 1
		# shrubs hug the outside of the walls, where the camera actually sees them
		var i := rng.randi() % count
		var side := -1.0 if rng.randf() < 0.5 else 1.0
		var p := _p(i, side * (HALF + WALL_OFFSET + rng.randf_range(1.5, 40.0)), 0.0) + Vector3(rng.randf_range(-2, 2), 0, rng.randf_range(-2, 2))
		if _near_track(p, HALF + WALL_OFFSET + 1.0):
			continue
		var sc := rng.randf_range(2.5, 6.0)
		var j := rng.randi() % shrubs.size()
		(per_shrub[j] as Array).append(Transform3D(Basis(Vector3.UP, rng.randf() * TAU).scaled(Vector3(sc, sc, sc)), p))
		n += 1
	for j in shrubs.size():
		var mmi := _multimesh(shrubs[j][0], null, per_shrub[j])
		mmi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		mmi.visibility_range_end = 350.0


func _multimesh(mesh: Mesh, material: Material, xfs: Array[Transform3D]) -> MultiMeshInstance3D:
	var mm := MultiMesh.new()
	mm.transform_format = MultiMesh.TRANSFORM_3D
	mm.mesh = mesh
	mm.instance_count = xfs.size()
	for i in xfs.size():
		mm.set_instance_transform(i, xfs[i])
	var mmi := MultiMeshInstance3D.new()
	mmi.multimesh = mm
	if material:
		mmi.material_override = material
	add_child(mmi)
	return mmi
