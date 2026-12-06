class_name Hud
extends CanvasLayer
## Dashboard, race info, standings and on-screen touch controls (shown only on touch screens).

var game: Node  # main.gd
var speed_label: Label
var unit_label: Label
var gear_label: Label
var aids_label: Label
var rpm_bg: ColorRect
var rpm_fill: ColorRect
var info_label: Label
var standings_label: Label
var standings_bg: ColorRect
var center_label: Label
var finish_panel: ColorRect
var finish_label: Label
var help_label: Label
var buttons: Array = []  # [TouchScreenButton, label, action, layout callable id]
var restart_button: TouchScreenButton
var touch := false


func setup(p_game: Node) -> void:
	game = p_game
	touch = DisplayServer.is_touchscreen_available() or "--touchui" in OS.get_cmdline_user_args()
	var root := Control.new()
	root.set_anchors_preset(Control.PRESET_FULL_RECT)
	root.mouse_filter = Control.MOUSE_FILTER_IGNORE
	add_child(root)

	speed_label = _label(root, 110, HORIZONTAL_ALIGNMENT_CENTER)
	unit_label = _label(root, 30, HORIZONTAL_ALIGNMENT_CENTER)
	unit_label.text = "km/h"
	gear_label = _label(root, 72, HORIZONTAL_ALIGNMENT_CENTER, Color(1, 0.8, 0.2))
	aids_label = _label(root, 30, HORIZONTAL_ALIGNMENT_CENTER, Color(1, 0.6, 0.1))
	rpm_bg = ColorRect.new()
	rpm_bg.color = Color(0, 0, 0, 0.5)
	root.add_child(rpm_bg)
	rpm_fill = ColorRect.new()
	root.add_child(rpm_fill)

	info_label = _label(root, 34, HORIZONTAL_ALIGNMENT_LEFT)
	info_label.position = Vector2(40, 30)
	standings_bg = ColorRect.new()
	standings_bg.color = Color(0, 0, 0, 0.35)
	root.add_child(standings_bg)
	standings_label = _label(root, 26, HORIZONTAL_ALIGNMENT_LEFT)
	center_label = _label(root, 160, HORIZONTAL_ALIGNMENT_CENTER)

	finish_panel = ColorRect.new()
	finish_panel.color = Color(0, 0, 0, 0.6)
	finish_panel.visible = false
	root.add_child(finish_panel)
	finish_label = _label(finish_panel, 44, HORIZONTAL_ALIGNMENT_CENTER)
	var credit := _label(finish_panel, 17, HORIZONTAL_ALIGNMENT_CENTER, Color(1, 1, 1, 0.6))
	credit.text = "Car model: CarConcept (Khronos glTF Sample Assets) - CC-BY 4.0   |   Sky, textures, props: Poly Haven - CC0"
	credit.position = Vector2(0, 368)
	credit.size = Vector2(860, 26)

	help_label = _label(root, 22, HORIZONTAL_ALIGNMENT_LEFT, Color(1, 1, 1, 0.85))
	help_label.text = "W/Up: Gas   S/Down: Brake / Reverse   A,D / Left,Right: Steer   Space: Handbrake   C: Camera   R: Reset   T: Traction control   Esc: Quit"

	_add_button("<", "steer_left", Vector2(250, 280), true)
	_add_button(">", "steer_right", Vector2(250, 280), true)
	_add_button("GAS", "accelerate", Vector2(240, 380), true)
	_add_button("BRAKE", "brake", Vector2(240, 250), true)
	_add_button("E-BRAKE", "handbrake", Vector2(240, 140), true)
	_add_button("CAM", "camera", Vector2(170, 100), false)
	_add_button("RESET", "reset_car", Vector2(170, 100), false)
	restart_button = _add_button("RESTART", "restart", Vector2(400, 130), false)


func _label(parent: Node, size: int, align: HorizontalAlignment, color := Color.WHITE) -> Label:
	var l := Label.new()
	var ls := LabelSettings.new()
	ls.font_size = size
	ls.font_color = color
	ls.outline_size = maxi(4, size / 10)
	ls.outline_color = Color(0, 0, 0, 0.8)
	l.label_settings = ls
	l.horizontal_alignment = align
	l.mouse_filter = Control.MOUSE_FILTER_IGNORE
	parent.add_child(l)
	return l


func _tex(size: Vector2i, fill: Color) -> ImageTexture:
	var img := Image.create_empty(size.x, size.y, false, Image.FORMAT_RGBA8)
	img.fill(fill)
	var b := 4
	var edge := Color(1, 1, 1, 0.75)
	img.fill_rect(Rect2i(0, 0, size.x, b), edge)
	img.fill_rect(Rect2i(0, size.y - b, size.x, b), edge)
	img.fill_rect(Rect2i(0, 0, b, size.y), edge)
	img.fill_rect(Rect2i(size.x - b, 0, b, size.y), edge)
	return ImageTexture.create_from_image(img)


func _add_button(text: String, action: String, size: Vector2, passby: bool) -> TouchScreenButton:
	var b := TouchScreenButton.new()
	var s := Vector2i(size)
	b.texture_normal = _tex(s, Color(0, 0, 0, 0.35))
	b.texture_pressed = _tex(s, Color(1, 1, 1, 0.45))
	b.action = action
	b.passby_press = passby
	b.visibility_mode = TouchScreenButton.VISIBILITY_ALWAYS
	b.visible = touch
	var l := _label(b, 40 if text.length() < 4 else 32, HORIZONTAL_ALIGNMENT_CENTER)
	l.text = text
	l.size = size
	l.vertical_alignment = VERTICAL_ALIGNMENT_CENTER
	add_child(b)
	buttons.append(b)
	return b


func _layout(vp: Vector2) -> void:
	var w := vp.x
	var h := vp.y
	# buttons: <, >, GAS, BRAKE, E-BRAKE, CAM, RESET, RESTART
	buttons[0].position = Vector2(50, h - 330)
	buttons[1].position = Vector2(330, h - 330)
	buttons[2].position = Vector2(w - 290, h - 430)
	buttons[3].position = Vector2(w - 560, h - 300)
	buttons[4].position = Vector2(w - 560, h - 470)
	buttons[5].position = Vector2(w - 200, 30)
	buttons[6].position = Vector2(w - 400, 30)
	buttons[7].position = Vector2(w * 0.5 - 200, h * 0.5 + 170)

	speed_label.position = Vector2(w * 0.5 - 200, h - 250)
	speed_label.size = Vector2(400, 130)
	unit_label.position = Vector2(w * 0.5 - 100, h - 120)
	unit_label.size = Vector2(200, 40)
	gear_label.position = Vector2(w * 0.5 + 200, h - 210)
	gear_label.size = Vector2(120, 90)
	aids_label.position = Vector2(w * 0.5 - 420, h - 180)
	aids_label.size = Vector2(240, 40)
	rpm_bg.position = Vector2(w * 0.5 - 234, h - 74)
	rpm_bg.size = Vector2(468, 30)
	standings_bg.position = Vector2(w - 390, 150)
	standings_label.position = Vector2(w - 375, 156)
	center_label.position = Vector2(0, h * 0.5 - 260)
	center_label.size = Vector2(w, 200)
	finish_panel.position = Vector2(w * 0.5 - 430, h * 0.5 - 260)
	finish_panel.size = Vector2(860, 400)
	finish_label.position = Vector2(0, 30)
	finish_label.size = Vector2(860, 340)
	help_label.position = Vector2(40, h - 50)


static func fmt(t: float) -> String:
	if t <= 0.0:
		return "-:--.---"
	var m := int(t / 60.0)
	return "%d:%06.3f" % [m, t - m * 60.0]


func _process(_dt: float) -> void:
	if game == null:
		return
	var vp := get_viewport().get_visible_rect().size
	_layout(vp)
	var car: Car = game.player
	if car == null:
		return

	speed_label.text = str(roundi(car.speed_kmh()))
	gear_label.text = "R" if car.gear < 0 else str(car.gear)
	var aids := ""
	if car.abs_active:
		aids += "ABS  "
	if car.tcs_active:
		aids += "TCS"
	if not car.tcs_enabled:
		aids = "TCS OFF"
	aids_label.text = aids
	var frac := clampf(car.engine_rpm / car.redline_rpm, 0.0, 1.0)
	rpm_fill.position = rpm_bg.position + Vector2(4, 4)
	rpm_fill.size = Vector2(460 * frac, 22)
	rpm_fill.color = Color(1, 0.1, 0.1) if frac > 0.9 else (Color(1, 0.7, 0.1) if frac > 0.75 else Color(0.2, 0.9, 0.3))

	var lap := clampi(car.laps_done + 1, 1, game.TOTAL_LAPS)
	var race_time: float = car.finish_time if car.finished else game.race_time()
	info_label.text = "POS  %d / %d\nLAP  %d / %d\nTIME %s\nLAST %s\nBEST %s" % [
		car.rank, game.cars.size(), lap, game.TOTAL_LAPS, fmt(race_time), fmt(car.last_lap), fmt(car.best_lap)]

	var sorted: Array = game.cars.duplicate()
	sorted.sort_custom(func(a, b): return a.rank < b.rank)
	var lines := PackedStringArray()
	for c in sorted:
		lines.append(("> " if c == car else "  ") + "%d. %s" % [c.rank, c.driver_name])
	standings_label.text = "\n".join(lines)
	standings_bg.size = Vector2(370, 14 + 38 * sorted.size())

	var st: int = game.state
	finish_panel.visible = false
	center_label.text = ""
	if st == game.State.COUNTDOWN:
		center_label.text = str(clampi(3 - int(floor(game.state_time)), 1, 3))
		center_label.label_settings.font_color = Color(1, 0.2, 0.1)
	elif st == game.State.RACING and game.state_time < 1.2:
		center_label.text = "GO!"
		center_label.label_settings.font_color = Color(0.2, 1, 0.3)
	elif st == game.State.FINISHED:
		finish_panel.visible = true
		var tail := "" if touch else "\n\nPress ENTER to race again"
		finish_label.text = "FINISHED  P%d\n\nTotal  %s\nBest lap  %s%s" % [car.finish_order, fmt(car.finish_time), fmt(car.best_lap), tail]
	restart_button.visible = st == game.State.FINISHED and touch
	help_label.visible = not touch and st != game.State.FINISHED and game.race_time() < 15.0
