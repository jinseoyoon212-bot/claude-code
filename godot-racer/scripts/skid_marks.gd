class_name SkidMarks
extends MultiMeshInstance3D
## Ring buffer of tyre-mark quads drawn with one MultiMesh.

const MAX_MARKS := 4000
var next := 0
var used := 0


func _ready() -> void:
	var q := QuadMesh.new()
	q.size = Vector2(0.24, 1.0)
	q.orientation = PlaneMesh.FACE_Y
	var m := StandardMaterial3D.new()
	m.albedo_color = Color(0.015, 0.015, 0.015, 0.6)
	m.transparency = BaseMaterial3D.TRANSPARENCY_ALPHA
	m.roughness = 1.0
	m.cull_mode = BaseMaterial3D.CULL_DISABLED
	q.material = m
	var mm := MultiMesh.new()
	mm.transform_format = MultiMesh.TRANSFORM_3D
	mm.mesh = q
	mm.instance_count = MAX_MARKS
	mm.visible_instance_count = 0
	multimesh = mm
	cast_shadow = GeometryInstance3D.SHADOW_CASTING_SETTING_OFF


func add_mark(a: Vector3, b: Vector3, normal: Vector3, _strength: float) -> void:
	var d := b - a
	var len := d.length()
	if len < 0.05:
		return
	var z := d / len
	var x := normal.cross(z).normalized()
	var basis := Basis(x, normal, z * len)
	multimesh.set_instance_transform(next, Transform3D(basis, (a + b) * 0.5 + normal * 0.02))
	next = (next + 1) % MAX_MARKS
	used = mini(used + 1, MAX_MARKS)
	multimesh.visible_instance_count = used


func clear() -> void:
	next = 0
	used = 0
	multimesh.visible_instance_count = 0
