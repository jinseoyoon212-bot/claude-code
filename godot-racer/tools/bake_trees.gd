extends SceneTree
## Renders each source tree from the side into an RGBA impostor texture (assets/trees/NAME.png).
## Run with a GPU/GL context: xvfb-run godot --rendering-driver opengl3 --script res://tools/bake_trees.gd

const TREES := {"fir_sapling": "res://bake_src/fir_sapling/fir_sapling_1k.gltf", "jacaranda_tree": "res://bake_src/jacaranda_tree/jacaranda_tree_1k.gltf"}
const H := 1024

func _initialize() -> void:
	_run.call_deferred()

func _aabb(n: Node, xf: Transform3D, acc: Array) -> void:
	var t := xf
	if n is Node3D:
		t = xf * (n as Node3D).transform
	if n is MeshInstance3D:
		var a: AABB = t * (n as MeshInstance3D).mesh.get_aabb()
		acc[0] = a if acc[0] == null else (acc[0] as AABB).merge(a)
	for c in n.get_children():
		_aabb(c, t, acc)

func _run() -> void:
	for name: String in TREES:
		var tree: Node3D = load(TREES[name]).instantiate()
		var acc := [null]
		_aabb(tree, Transform3D(), acc)
		var box: AABB = acc[0]
		var width := maxf(box.size.x, box.size.z)
		var aspect := width / box.size.y
		var w := int(ceil(H * aspect / 4.0)) * 4
		var vp := SubViewport.new()
		vp.size = Vector2i(w, H)
		vp.transparent_bg = true
		vp.msaa_3d = Viewport.MSAA_8X
		vp.render_target_update_mode = SubViewport.UPDATE_ALWAYS
		vp.own_world_3d = true
		root.add_child(vp)
		var env := Environment.new()
		env.background_mode = Environment.BG_CLEAR_COLOR
		env.ambient_light_source = Environment.AMBIENT_SOURCE_COLOR
		env.ambient_light_color = Color(0.75, 0.8, 0.75)
		env.ambient_light_energy = 0.55
		env.tonemap_mode = Environment.TONE_MAPPER_LINEAR
		var we := WorldEnvironment.new()
		we.environment = env
		vp.add_child(we)
		var sun := DirectionalLight3D.new()
		sun.rotation_degrees = Vector3(-50, 20, 0)
		sun.light_energy = 0.9
		vp.add_child(sun)
		vp.add_child(tree)
		var cam := Camera3D.new()
		cam.projection = Camera3D.PROJECTION_ORTHOGONAL
		cam.size = box.size.y
		cam.keep_aspect = Camera3D.KEEP_HEIGHT
		var c := box.get_center()
		cam.position = Vector3(c.x, c.y, box.end.z + 50.0)
		cam.near = 1.0
		cam.far = 200.0
		vp.add_child(cam)
		cam.current = true
		for k in 6:
			await process_frame
		await RenderingServer.frame_post_draw
		var img := vp.get_texture().get_image()
		img.convert(Image.FORMAT_RGBA8)
		img.save_png("res://assets/trees/%s.png" % name)
		# height in metres and base offset (ground at box.position.y) for placement
		print("BAKED %s size=%dx%d height=%.3f width=%.3f base=%.3f" % [name, w, H, box.size.y, width, box.position.y])
		vp.queue_free()
	quit()
# Source models are not kept in the repo (≈230 MB). To re-bake: download the Poly Haven glTF 1k versions of
# fir_sapling and jacaranda_tree into res://bake_src/<name>/, run --import, run this script, then split
# fir_sapling.png into fir_0..2.png (one sapling each) and trim jacaranda_tree.png into jacaranda.png.
