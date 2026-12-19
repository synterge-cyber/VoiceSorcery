package dev.voicesorcery.program.model;

public enum NodeCategory {
	EMITTER("emitter"),
	EFFECT("effect"),
	SHAPE("shape"),
	TIMING("timing"),
	TRIGGER("trigger"),
	COST("cost");

	private final String code;

	NodeCategory(String code) {
		this.code = code;
	}

	public String code() {
		return code;
	}

	public static NodeCategory fromCode(String code) {
		if (code == null) {
			return null;
		}
		for (NodeCategory category : values()) {
			if (category.code.equals(code)) {
				return category;
			}
		}
		return null;
	}
}
