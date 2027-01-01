package main.java.general;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** Read-only Woodhallow timing. Reflection is discovered once, then a poll reads five fields. */
final class ClientStationTiming {
	private record Fields(Field round, Field deadline, Field forage, Field fraying, Field exploring) { }
	private static Field field(Class<?> type, String name) {
		try { return type.getField(name); }
		catch (NoSuchFieldException e) { return null; }
	}
	private static final ClassValue<Fields> FIELDS = new ClassValue<>() {
		@Override protected Fields computeValue(Class<?> type) {
			return new Fields(field(type, "round"), field(type, "roundEndsAt"), field(type, "forageEnabled"),
					field(type, "fraying"), field(type, "exploring"));
		}
	};
	private record ContextField(Field field, Method client, Method localTime) { }
	private static final ClassValue<List<ContextField>> CONTEXTS = new ClassValue<>() {
		@Override protected List<ContextField> computeValue(Class<?> type) {
			List<ContextField> found = new ArrayList<>();
			for (Class<?> c = type; c != null && !c.getName().startsWith("java"); c = c.getSuperclass()) {
				for (Field f : c.getDeclaredFields()) {
					if (Modifier.isStatic(f.getModifiers())) continue;
					try {
						// These are the same context/client methods used by Woodhallow's countdown.
						Method client = f.getType().getMethod("gk");
						Method local = client.getReturnType().getMethod("b", long.class);
						if (local.getReturnType() == long.class && f.trySetAccessible())
							found.add(new ContextField(f, client, local));
					} catch (NoSuchMethodException | RuntimeException ignored) { }
				}
			}
			return found;
		}
	};
	private Object context;
	private Method client, localTime;

	/** Called during the existing bounded scene discovery, never a second tree scan. */
	void discoverClock(Object view) {
		if (context != null) return;
		for (ContextField candidate : CONTEXTS.get(view.getClass())) {
			try {
				Object value = candidate.field().get(view);
				if (value == null || candidate.client().invoke(value) == null) continue;
				context = value;
				client = candidate.client();
				localTime = candidate.localTime();
				return;
			} catch (ReflectiveOperationException | RuntimeException ignored) { }
		}
	}

	/** Missing fields/clock fail closed to chat timing; raw server time is never treated as local. */
	boolean poll(Object scene, StationClock clock, long now) {
		if (clock == null) return false;
		Fields f = FIELDS.get(scene.getClass());
		if (f.round() == null || f.deadline() == null || f.forage() == null
				|| f.fraying() == null || f.exploring() == null || context == null) return false;
		try {
			long serverEnd = f.deadline().getLong(scene);
			long end = serverEnd <= 0 ? 0 : (long) localTime.invoke(client.invoke(context), serverEnd);
			clock.clientState(scene, f.round().getInt(scene), f.forage().getBoolean(scene),
					f.fraying().getBoolean(scene), f.exploring().getBoolean(scene), end, now);
			return true;
		} catch (ReflectiveOperationException | RuntimeException e) {
			// Reacquire a replacement context during the next normal scene search.
			context = null;
			return false;
		}
	}
}
