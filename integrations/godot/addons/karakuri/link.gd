extends Node

var _bridge: Object

func _ready() -> void:
    if OS.get_name() != "Android" or not OS.is_debug_build():
        return
    var wrapper := Engine.get_singleton("JavaClassWrapper")
    if not wrapper:
        push_error("Android JavaClassWrapper is unavailable")
        return
    var bridge_class: Object = wrapper.wrap("io.github.qusamulab.karakuri.EngineBridge")
    if bridge_class:
        _bridge = bridge_class.new()
    else:
        push_error("Include the karakuri Android library in the debug export")

func register_field(id: String, label: String, kind: String, initial: String, category := "General") -> void:
    if _bridge:
        _bridge.register(id, label, kind, initial, category)

func sync(id: String, current: String) -> String:
    return _bridge.sync(id, current) if _bridge else current

func allow(edits := false) -> void:
    if _bridge:
        var runtime := Engine.get_singleton("AndroidRuntime")
        if runtime:
            _bridge.allow(runtime.getActivity(), edits)

func revoke() -> void:
    if _bridge:
        _bridge.revoke()

func last_error() -> String:
    return _bridge.lastError() if _bridge else ""

func _exit_tree() -> void:
    if _bridge:
        _bridge.close()
        _bridge = null
