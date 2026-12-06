class_name CarBody
extends RefCounted
## Builds a smooth sports-car body by lofting super-ellipse cross sections along the car.
## Car space: -Z forward, +X right, +Y up. Origin = centre of the physics box.

const RING := 32
const EXPONENT := 3.2
const BODY := 0
const GLASS := 1
const ROOF := 2

const FRONT_AXLE_Z := -1.35
const REAR_AXLE_Z := 1.30
const WHEEL_CENTRE_Y := -0.32


static func build(paint: Color) -> Dictionary:
	var root := Node3D.new()

	var paint_mat := StandardMaterial3D.new()
	paint_mat.albedo_color = paint
	paint_mat.metallic = 0.55
	paint_mat.roughness = 0.25
	paint_mat.clearcoat_enabled = true
	paint_mat.clearcoat = 1.0
	paint_mat.clearcoat_roughness = 0.04

	var glass_mat := Geo.mat(Color(0.02, 0.025, 0.035), 0.03, 0.4)
	var dark_mat := Geo.mat(Color(0.025, 0.025, 0.028), 0.55, 0.2)

	root.add_child(Geo.mesh_node(_loft(BODY, -2.25, 2.25, 110), paint_mat))
	root.add_child(Geo.mesh_node(_loft(GLASS, -0.88, 1.36, 50), glass_mat))
	root.add_child(Geo.mesh_node(_loft(ROOF, -0.30, 0.86, 24), paint_mat))

	# Details
	root.add_child(Geo.box(Vector3(1.55, 0.10, 0.05), dark_mat, Vector3(0, -0.20, -2.22)))          # grille
	root.add_child(Geo.box(Vector3(1.50, 0.12, 0.25), dark_mat, Vector3(0, -0.30, 2.15)))           # diffuser
	root.add_child(Geo.box(Vector3(1.70, 0.03, 0.30), paint_mat, Vector3(0, 0.42, 2.02)))           # wing
	root.add_child(Geo.box(Vector3(0.05, 0.16, 0.12), dark_mat, Vector3(-0.55, 0.33, 2.02)))        # wing posts
	root.add_child(Geo.box(Vector3(0.05, 0.16, 0.12), dark_mat, Vector3(0.55, 0.33, 2.02)))
	root.add_child(Geo.box(Vector3(0.12, 0.07, 0.16), dark_mat, Vector3(-0.98, 0.30, -0.70)))       # mirrors
	root.add_child(Geo.box(Vector3(0.12, 0.07, 0.16), dark_mat, Vector3(0.98, 0.30, -0.70)))

	var head_mat := Geo.emissive(Color(1.0, 0.96, 0.88), 2.0)
	var tail_mat := Geo.emissive(Color(0.9, 0.02, 0.02), 1.0)
	for sx: float in [-1.0, 1.0]:
		root.add_child(Geo.box(Vector3(0.38, 0.07, 0.06), head_mat, Vector3(sx * 0.58, -0.02, -2.19)))
		root.add_child(Geo.box(Vector3(0.42, 0.07, 0.05), tail_mat, Vector3(sx * 0.55, 0.06, 2.21)))
	return { "root": root, "tail_material": tail_mat }


static func _cr(vals: Array, zs: Array, z: float) -> float:
	# 1D Catmull-Rom through station values
	var n := zs.size()
	if z <= zs[0]:
		return vals[0]
	if z >= zs[n - 1]:
		return vals[n - 1]
	var i := 1
	while z > zs[i]:
		i += 1
	var t: float = (z - zs[i - 1]) / (zs[i] - zs[i - 1])
	var p0: float = vals[max(i - 2, 0)]
	var p1: float = vals[i - 1]
	var p2: float = vals[i]
	var p3: float = vals[min(i + 1, n - 1)]
	return 0.5 * ((2.0 * p1) + (-p0 + p2) * t + (2.0 * p0 - 5.0 * p1 + 4.0 * p2 - p3) * t * t + (-p0 + 3.0 * p1 - 3.0 * p2 + p3) * t * t * t)


## Returns (half width, bottom y, top y, width factor at the top)
static func _profile(kind: int, z: float) -> Vector4:
	match kind:
		BODY:
			var zs := [-2.25, -2.12, -1.85, -1.30, -0.80, 0.30, 1.40, 1.95, 2.25]
			var hw := [0.66, 0.84, 0.90, 0.93, 0.93, 0.92, 0.94, 0.91, 0.82]
			var top := [-0.10, 0.02, 0.12, 0.19, 0.22, 0.24, 0.26, 0.25, 0.15]
			var bot := [-0.28, -0.35, -0.38, -0.39, -0.39, -0.39, -0.39, -0.36, -0.28]
			var bottom := _cr(bot, zs, z)
			# wheel arches
			for zc: float in [FRONT_AXLE_Z, REAR_AXLE_Z]:
				var dz: float = z - zc
				var r := 0.43
				if absf(dz) < r:
					bottom = maxf(bottom, WHEEL_CENTRE_Y + sqrt(r * r - dz * dz))
			return Vector4(_cr(hw, zs, z), bottom, _cr(top, zs, z), 0.84)
		GLASS:
			var zs := [-0.88, -0.60, -0.15, 0.45, 0.95, 1.36]
			var top := [0.20, 0.40, 0.57, 0.60, 0.49, 0.25]
			var hw := [0.84, 0.80, 0.76, 0.75, 0.76, 0.80]
			var body := _profile(BODY, z)
			return Vector4(_cr(hw, zs, z), body.y + 0.25, _cr(top, zs, z), 0.74)
		_:
			var g := _profile(GLASS, z)
			return Vector4(g.x * 0.86, g.z - 0.035, g.z + 0.012, 0.85)


static func _loft(kind: int, z0: float, z1: float, steps: int) -> ArrayMesh:
	var rings: Array = []
	var centres: Array = []
	for i in steps + 1:
		var z := lerpf(z0, z1, float(i) / steps)
		var p := _profile(kind, z)
		var hw := p.x
		var bot := p.y
		var top := maxf(p.z, bot + 0.01)
		var mid := (bot + top) * 0.5
		var hh := (top - bot) * 0.5
		var ring := PackedVector3Array()
		for j in RING:
			var a := TAU * j / RING
			var c := cos(a)
			var s := sin(a)
			var ex := 2.0 / EXPONENT
			var x := hw * signf(c) * pow(absf(c), ex)
			var y := mid + hh * signf(s) * pow(absf(s), ex)
			var k := clampf((y - bot) / (top - bot), 0.0, 1.0)
			x *= lerpf(1.0, p.w, k * k)
			ring.append(Vector3(x, y, z))
		rings.append(ring)
		centres.append(Vector3(0, mid, z))

	# Smooth outward normals
	var normals: Array = []
	for i in rings.size():
		var nr := PackedVector3Array()
		var ring: PackedVector3Array = rings[i]
		var prev: PackedVector3Array = rings[max(i - 1, 0)]
		var next: PackedVector3Array = rings[min(i + 1, rings.size() - 1)]
		for j in RING:
			var around := ring[(j + 1) % RING] - ring[(j - 1 + RING) % RING]
			var along := next[j] - prev[j]
			var n := around.cross(along).normalized()
			if n.dot(ring[j] - centres[i]) < 0.0:
				n = -n
			nr.append(n)
		normals.append(nr)

	var st := Geo.new_st()
	for i in steps:
		var r0: PackedVector3Array = rings[i]
		var r1: PackedVector3Array = rings[i + 1]
		var n0: PackedVector3Array = normals[i]
		var n1: PackedVector3Array = normals[i + 1]
		for j in RING:
			var j2 := (j + 1) % RING
			var face := (n0[j] + n0[j2] + n1[j] + n1[j2]).normalized()
			Geo.tri(st, r0[j], r0[j2], r1[j2], n0[j], n0[j2], n1[j2], face)
			Geo.tri(st, r0[j], r1[j2], r1[j], n0[j], n1[j2], n1[j], face)
	# End caps
	for e in 2:
		var idx := 0 if e == 0 else steps
		var ring: PackedVector3Array = rings[idx]
		var c: Vector3 = centres[idx]
		var n := Vector3(0, 0, -1) if e == 0 else Vector3(0, 0, 1)
		for j in RING:
			Geo.tri(st, c, ring[j], ring[(j + 1) % RING], n, n, n, n)
	return st.commit()
