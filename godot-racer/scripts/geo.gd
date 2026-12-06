class_name Geo
extends RefCounted
## Mesh / material helpers shared by the track and the car.

## Adds a triangle whose visible side faces `face_n`.
## Godot treats clockwise triangles as front faces, so (b-a)x(c-a) must point away from the viewer.
static func tri(st: SurfaceTool, a: Vector3, b: Vector3, c: Vector3, na: Vector3, nb: Vector3, nc: Vector3,
		face_n: Vector3, uva := Vector2.ZERO, uvb := Vector2.ZERO, uvc := Vector2.ZERO) -> void:
	if (b - a).cross(c - a).dot(face_n) > 0.0:
		var t := b; b = c; c = t
		var tn := nb; nb = nc; nc = tn
		var tu := uvb; uvb = uvc; uvc = tu
	st.set_normal(na); st.set_uv(uva); st.add_vertex(a)
	st.set_normal(nb); st.set_uv(uvb); st.add_vertex(b)
	st.set_normal(nc); st.set_uv(uvc); st.add_vertex(c)


## Quad a-b-c-d (in order around the edge) with a flat normal.
static func quad(st: SurfaceTool, a: Vector3, b: Vector3, c: Vector3, d: Vector3, n: Vector3,
		uva := Vector2.ZERO, uvb := Vector2.ZERO, uvc := Vector2.ZERO, uvd := Vector2.ZERO) -> void:
	tri(st, a, b, c, n, n, n, n, uva, uvb, uvc)
	tri(st, a, c, d, n, n, n, n, uva, uvc, uvd)


## Same as quad() but with a vertex colour.
static func quad_c(st: SurfaceTool, a: Vector3, b: Vector3, c: Vector3, d: Vector3, n: Vector3, col: Color) -> void:
	st.set_color(col)
	quad(st, a, b, c, d, n)


static func new_st() -> SurfaceTool:
	var st := SurfaceTool.new()
	st.begin(Mesh.PRIMITIVE_TRIANGLES)
	return st


static func noise_tex(freq: float, c0: Color, c1: Color, normal_map: bool, size: int, seed_val: int,
		cellular := false) -> NoiseTexture2D:
	var n := FastNoiseLite.new()
	n.noise_type = FastNoiseLite.TYPE_CELLULAR if cellular else FastNoiseLite.TYPE_SIMPLEX_SMOOTH
	n.frequency = freq
	n.fractal_octaves = 5
	n.seed = seed_val
	var t := NoiseTexture2D.new()
	t.width = size
	t.height = size
	t.seamless = true
	t.noise = n
	if normal_map:
		t.as_normal_map = true
		t.bump_strength = 6.0
	else:
		var g := Gradient.new()
		g.set_color(0, c0)
		g.set_color(1, c1)
		t.color_ramp = g
	return t


static func mat(color: Color, roughness := 0.8, metallic := 0.0) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	m.albedo_color = color
	m.roughness = roughness
	m.metallic = metallic
	return m


static func emissive(color: Color, energy: float) -> StandardMaterial3D:
	var m := mat(color, 0.3)
	m.emission_enabled = true
	m.emission = color
	m.emission_energy_multiplier = energy
	return m


static func mesh_node(mesh: Mesh, material: Material = null, pos := Vector3.ZERO) -> MeshInstance3D:
	var mi := MeshInstance3D.new()
	mi.mesh = mesh
	if material:
		mi.material_override = material
	mi.position = pos
	return mi


static func box(size: Vector3, material: Material, pos := Vector3.ZERO) -> MeshInstance3D:
	var b := BoxMesh.new()
	b.size = size
	return mesh_node(b, material, pos)


## PBR material from the Poly Haven texture set res://assets/tex/NAME_{albedo,normal,rough}.jpg (CC0).
static func pbr(name: String, tint := Color.WHITE, normal_strength := 1.0) -> StandardMaterial3D:
	var m := StandardMaterial3D.new()
	var base := "res://assets/tex/%s_" % name
	m.albedo_texture = load(base + "albedo.jpg")
	m.albedo_color = tint
	m.normal_enabled = true
	m.normal_texture = load(base + "normal.jpg")
	m.normal_scale = normal_strength
	m.roughness_texture = load(base + "rough.jpg")
	m.roughness_texture_channel = BaseMaterial3D.TEXTURE_CHANNEL_GREEN
	m.roughness = 1.0
	m.texture_filter = BaseMaterial3D.TEXTURE_FILTER_LINEAR_WITH_MIPMAPS_ANISOTROPIC
	return m


## Collects every mesh in an imported model scene (with its node transform baked in as the 2nd item).
static func model_meshes(path: String) -> Array:
	var out := []
	var root: Node = load(path).instantiate()
	_collect(root, Transform3D(), out)
	root.free()
	return out


static func _collect(n: Node, xf: Transform3D, out: Array) -> void:
	var t := xf
	if n is Node3D:
		t = xf * (n as Node3D).transform
	if n is MeshInstance3D:
		out.append([(n as MeshInstance3D).mesh, t])
	for c in n.get_children():
		_collect(c, t, out)
