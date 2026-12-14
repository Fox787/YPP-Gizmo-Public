package main.java.general;

import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

class PurserCheckTest {
	@Test
	void everyStartLineCountsOncePerCheck() {
		PurserCheck check = new PurserCheck();
		assertTrue(check.due("The purser is checking a manifest. Stand by.", 1_000));
		assertFalse(check.due("The purser is checking a manifest before we engage. Stand by.", 5_000));
		assertTrue(check.due("The purser is checking a manifest before we go ashore. Stand by.", 20_000));
		assertTrue(check.due("The purser is checking a manifest. The heathens can wait.", 40_000));
	}

	@Test
	void otherPurserLinesAndChatDoNot() {
		PurserCheck check = new PurserCheck();
		for (String line : new String[]{"Manifest checked. Back to it!", "Manifest checked.",
				"The purser already has your manifest. Stand by while the others are checked.",
				"Purser Pete has nowt fer ye this time.",
				"Ozpin says, \"The purser is checking a manifest. Stand by.\"",
				"Delores trade chats, \"buying purser pete trinkets\"", null})
			assertFalse(check.due(line, 1_000), line);
	}

	@Test
	void theSoundIsBundledAndPlayable() throws Exception {
		try (InputStream in = Sounds.resource(Sounds.PURSER)) { assertNotNull(in); }
		byte[] wav = Sounds.scaled(Sounds.PURSER, 50);
		assertNotNull(wav);
		assertTrue(wav.length > 44);
	}
}
