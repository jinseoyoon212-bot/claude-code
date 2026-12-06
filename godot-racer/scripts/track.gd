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
	_build_scenery()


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
	var tex := 256 if mobile else 512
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
	var asphalt_mat := StandardMaterial3D.new()
	asphalt_mat.albedo_texture = Geo.noise_tex(0.06, Color(0.055, 0.055, 0.06), Color(0.15, 0.15, 0.155), false, tex, 3)
	asphalt_mat.roughness = 0.9
	asphalt_mat.normal_enabled = true
	asphalt_mat.normal_texture = Geo.noise_tex(0.35, Color.BLACK, Color.WHITE, true, tex, 4)
	asphalt_mat.normal_scale = 0.5
	_add_surface(asphalt.commit(), asphalt_mat, true, false)

	var line_mat := Geo.mat(Color(0.85, 0.85, 0.85), 0.7)
	line_mat.vertex_color_use_as_albedo = true
	_add_surface(lines.commit(), line_mat, false, false)

	var curb_mat := Geo.mat(Color.WHITE, 0.55)
	curb_mat.vertex_color_use_as_albedo = true
	_add_surface(curbs.commit(), curb_mat, true, false)

	runoff.generate_tangents()
	var gravel := StandardMaterial3D.new()
	gravel.albedo_texture = Geo.noise_tex(0.25, Color(0.36, 0.31, 0.24), Color(0.6, 0.55, 0.46), false, tex, 7, true)
	gravel.roughness = 1.0
	gravel.normal_enabled = true
	gravel.normal_texture = Geo.noise_tex(0.25, Color.BLACK, Color.WHITE, true, tex, 7, true)
	_add_surface(runoff.commit(), gravel, true, true)

	walls.generate_tangents()
	var concrete := StandardMaterial3D.new()
	concrete.albedo_texture = Geo.noise_tex(0.08, Color(0.5, 0.5, 0.49), Color(0.72, 0.72, 0.7), false, tex, 9)
	concrete.roughness = 0.95
	_add_surface(walls.commit(), concrete, true, false)

	# Grass ground (world triplanar texture) + collision
	var plane := PlaneMesh.new()
	plane.size = Vector2(6000, 6000)
	var grass := StandardMaterial3D.new()
	grass.albedo_texture = Geo.noise_tex(0.02, Color(0.05, 0.13, 0.03), Color(0.16, 0.26, 0.06), false, tex, 11)
	grass.uv1_triplanar = true
	grass.uv1_world_triplanar = true
	grass.uv1_scale = Vector3(0.12, 0.12, 0.12)
	grass.roughness = 1.0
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

func _build_scenery() -> void:
	var rng := RandomNumberGenerator.new()
	rng.seed = 1337
	var trunk_xf: Array[Transform3D] = []
	var leaf_xf: Array[Transform3D] = []
	var clear := HALF + WALL_OFFSET + 8.0
	for k in 1800:
		var p := Vector3(rng.randf_range(-300, 760), 0, rng.randf_range(-200, 980))
		var near := false
		for i in range(0, count, 4):
			if Vector2(pts[i].x - p.x, pts[i].z - p.z).length_squared() < clear * clear:
				near = true
				break
		if near:
			continue
		var s := rng.randf_range(0.8, 1.5)
		trunk_xf.append(Transform3D(Basis().scaled(Vector3(s, s, s)), p + Vector3(0, 1.5 * s, 0)))
		leaf_xf.append(Transform3D(Basis(Vector3.UP, rng.randf() * TAU).scaled(Vector3(s, s * rng.randf_range(0.9, 1.3), s)), p + Vector3(0, 5.5 * s, 0)))
	var trunk := CylinderMesh.new()
	trunk.top_radius = 0.18
	trunk.bottom_radius = 0.28
	trunk.height = 3.0
	trunk.radial_segments = 8
	var leaves := CylinderMesh.new()
	leaves.top_radius = 0.0
	leaves.bottom_radius = 2.4
	leaves.height = 7.0
	leaves.radial_segments = 10
	_multimesh(trunk, Geo.mat(Color(0.2, 0.12, 0.06), 1.0), trunk_xf)
	_multimesh(leaves, Geo.mat(Color(0.05, 0.16, 0.05), 0.95), leaf_xf)

	# Distant mountains for a horizon
	var mountain_mat := Geo.mat(Color(0.22, 0.27, 0.2), 1.0)
	var mrng := RandomNumberGenerator.new()
	mrng.seed = 7
	for k in 16:
		var a := TAU * k / 16.0 + mrng.randf() * 0.3
		var r := mrng.randf_range(1900, 2600)
		var m := CylinderMesh.new()
		m.top_radius = mrng.randf_range(10, 60)
		m.bottom_radius = mrng.randf_range(450, 800)
		m.height = mrng.randf_range(160, 380)
		m.radial_segments = 9
		var mi := Geo.mesh_node(m, mountain_mat, Vector3(200 + cos(a) * r, m.height * 0.5 - 10.0, 390 + sin(a) * r))
		mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		add_child(mi)

	# Grandstands on the left of the main straight, gantry over the start line
	var stand_mat := Geo.mat(Color(0.42, 0.43, 0.46), 0.8)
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


func _multimesh(mesh: Mesh, material: Material, xfs: Array[Transform3D]) -> void:
	var mm := MultiMesh.new()
	mm.transform_format = MultiMesh.TRANSFORM_3D
	mm.mesh = mesh
	mm.instance_count = xfs.size()
	for i in xfs.size():
		mm.set_instance_transform(i, xfs[i])
	var mmi := MultiMeshInstance3D.new()
	mmi.multimesh = mm
	mmi.material_override = material
	add_child(mmi)
