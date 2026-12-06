class_name CarModel
## Wraps the Khronos "CarConcept" glTF model (CC-BY 4.0, see CREDITS.md) for use as a game car.
## The model faces +Z with its own ground at y=0; the game car faces -Z, so the model is turned 180°
## and lowered so that its wheel centres sit where the suspension puts them at static ride height.

const SCENE_PATH := "res://assets/car/CarConcept.glb"
const MODEL_OFFSET := Vector3(0.0, -0.70, 0.0855)  # car-space position of the model origin
const WHEEL_RADIUS := 0.384
const WHEEL_NODES := ["WheelFrontL", "WheelFrontR", "WheelRearL", "WheelRearR"]  # FL, FR, RL, RR in game space
# eye point of the central driving seat, in car space
const COCKPIT_EYE := Vector3(0.0, 0.28, -0.21)  # model (0, 0.98, 0.30): clear of the roof lining

# Trademarked logo parts that are not covered by the model's licence.
const HIDDEN := ["License Plate", "InteriorSteeringEmblem"]
# Small parts that only matter from up close: hidden on AI cars to save draw calls.
const DETAIL_PREFIXES := ["InteriorPedal", "InteriorSteering", "InteriorDoor", "BodyDoorRHandle", "BodyDoorLHandle",
	"BodyWindshieldWipers", "InteriorDash", "BodyWindshieldGasket", "BodyDoorRWindowGasket", "BodyDoorLWindowGasket"]

# Only these materials really glow; the others carry stray glTF emissive maps that render as flat white.
const LIGHT_MATERIALS := ["Headlight", "Brakelight", "Signallight", "Dashboard"]

static var _scene: PackedScene
static var _shared := {}  # material name -> fixed shared material


## Returns {root, wheels (Array[Node3D], already re-centred), brake_material, steering (Node3D or null),
## steering_basis}.
static func build(paint: Color, detailed: bool) -> Dictionary:
	if _scene == null:
		_scene = load(SCENE_PATH)
	var model: Node3D = _scene.instantiate()
	var root := Node3D.new()
	root.name = "Model"
	root.transform = Transform3D(Basis(Vector3.UP, PI), MODEL_OFFSET)
	root.add_child(model)

	var paint1 := StandardMaterial3D.new()
	paint1.albedo_color = paint
	paint1.metallic = 0.55
	paint1.roughness = 0.24
	paint1.clearcoat_enabled = true
	paint1.clearcoat = 1.0
	paint1.clearcoat_roughness = 0.06
	var paint2 := StandardMaterial3D.new()
	paint2.albedo_color = Color(0.025, 0.025, 0.028)
	paint2.metallic = 0.3
	paint2.roughness = 0.38
	paint2.clearcoat_enabled = true
	paint2.clearcoat = 0.6
	var accent := StandardMaterial3D.new()
	accent.albedo_color = paint.darkened(0.35)
	accent.roughness = 0.45
	var brake := StandardMaterial3D.new()
	brake.albedo_color = Color(0.05, 0.0, 0.0)
	brake.emission_enabled = true
	brake.emission = Color(1.0, 0.03, 0.02)
	brake.emission_energy_multiplier = 1.0
	var per_car := {"Paint 1 Carmine": paint1, "Paint 2 Carmine": paint2, "Interior 3 Carmine": accent, "Brakelight": brake}

	_process_node(model, per_car, detailed)

	# Pull the four wheels out of the body so the car script can steer and spin them.
	var body := model.get_node("BodyUnderside")
	var wheels: Array[Node3D] = []
	for wn: String in WHEEL_NODES:
		var w: Node3D = body.get_node(wn)
		var axle_sign := signf(_model_space(w).basis.x.x)
		body.remove_child(w)
		w.owner = null
		# front wheels are modelled steered 30°: keep only the axle direction, spin is applied later
		w.transform = Transform3D(Basis(Vector3.UP, PI if axle_sign < 0.0 else 0.0), Vector3.ZERO)
		var holder := Node3D.new()
		holder.name = wn
		holder.basis = Basis(Vector3.UP, PI)  # same 180° turn as the body
		holder.add_child(w)
		wheels.append(holder)

	var steering: Node3D = null
	var steering_basis := Basis()
	if detailed:
		steering = body.get_node_or_null("InteriorSteeringCylinder")
		if steering:
			steering_basis = steering.basis
	return {"root": root, "wheels": wheels, "brake_material": brake, "steering": steering, "steering_basis": steering_basis}


static func _model_space(n: Node3D) -> Transform3D:
	var t := Transform3D()
	var cur: Node = n
	while cur is Node3D:
		t = (cur as Node3D).transform * t
		cur = cur.get_parent()
	return t


static func _process_node(n: Node, per_car: Dictionary, detailed: bool) -> void:
	var nm := String(n.name)
	if n is Node3D and nm in HIDDEN:
		(n as Node3D).visible = false
	if n is MeshInstance3D:
		var mi := n as MeshInstance3D
		if not detailed:
			for p: String in DETAIL_PREFIXES:
				if nm.begins_with(p):
					mi.visible = false
		if nm.begins_with("Interior") or nm.contains("Handle") or nm.contains("Wiper") or nm.contains("Gasket") \
				or nm.contains("Mirror") or nm.contains("Brake"):
			mi.cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF
		for s in mi.mesh.get_surface_count():
			var m := mi.mesh.surface_get_material(s)
			if m == null:
				continue
			var key := m.resource_name
			if per_car.has(key):
				mi.set_surface_override_material(s, per_car[key])
			else:
				var fixed := _fixed(m)
				if fixed != m:
					mi.set_surface_override_material(s, fixed)
	for c in n.get_children():
		_process_node(c, per_car, detailed)


## Corrects glTF materials that Godot does not render as intended (transmission glass, stray white emission).
static func _fixed(m: Material) -> Material:
	var key := m.resource_name
	if _shared.has(key):
		return _shared[key]
	var out: Material = m
	var sm := m as StandardMaterial3D
	if sm:
		if key == "Glass":
			var g := StandardMaterial3D.new()
			g.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
			g.albedo_color = Color(0.03, 0.04, 0.05, 0.42)
			g.metallic = 0.0
			g.roughness = 0.03
			g.metallic_specular = 0.2
			g.cull_mode = BaseMaterial3D.CULL_BACK
			out = g
		elif sm.emission_enabled and not key in LIGHT_MATERIALS:
			var c := sm.duplicate() as StandardMaterial3D
			c.emission_enabled = false
			if key == "Mirror":
				c.albedo_color = Color(0.85, 0.87, 0.9)
				c.roughness = 0.02
			out = c
		elif key == "Headlight":
			var c := sm.duplicate() as StandardMaterial3D
			c.emission_energy_multiplier = 4.0
			out = c
	_shared[key] = out
	return out
