package com.threerings.yohoho.island.data;

/** Test stand-in for the client's Woodhallow scene object: only the public field Gizmo reads. */
public class WerewolfIsleSceneObject extends com.threerings.whirled.data.SceneObject {
	public int packWerewolves;
	public boolean fraying;
	public int round = -1;
	public long roundEndsAt;
	public boolean forageEnabled, exploring;
	public final java.util.List<Occupant> occupantInfo = new java.util.ArrayList<>();
	public static class Occupant {
		public String username;
		public int activity;
		public byte role;
	}
}
