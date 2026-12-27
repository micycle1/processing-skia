package com.github.micycle1.skia;

import static org.lwjgl.glfw.GLFW.*;

import java.util.HashMap;
import java.util.Map;

import processing.core.PConstants;

/** Translates GLFW's keys to the key codes and characters that Processing's default renderer gives. */
final class KeyCodes {

	/** Keys that have a code but no character. */
	private static final Map<Integer, Integer> CODED = new HashMap<>();
	/** Number pad keys, and what they are while num lock is off. */
	private static final Map<Integer, Integer> UNLOCKED = new HashMap<>();
	/** Keys whose code isn't the same as GLFW's, and that have a character. */
	private static final Map<Integer, Integer> OTHERS = new HashMap<>();

	static {
		CODED.put(GLFW_KEY_UP, java.awt.event.KeyEvent.VK_UP);
		CODED.put(GLFW_KEY_DOWN, java.awt.event.KeyEvent.VK_DOWN);
		CODED.put(GLFW_KEY_LEFT, java.awt.event.KeyEvent.VK_LEFT);
		CODED.put(GLFW_KEY_RIGHT, java.awt.event.KeyEvent.VK_RIGHT);
		CODED.put(GLFW_KEY_LEFT_SHIFT, java.awt.event.KeyEvent.VK_SHIFT);
		CODED.put(GLFW_KEY_RIGHT_SHIFT, java.awt.event.KeyEvent.VK_SHIFT);
		CODED.put(GLFW_KEY_LEFT_CONTROL, java.awt.event.KeyEvent.VK_CONTROL);
		CODED.put(GLFW_KEY_RIGHT_CONTROL, java.awt.event.KeyEvent.VK_CONTROL);
		CODED.put(GLFW_KEY_LEFT_ALT, java.awt.event.KeyEvent.VK_ALT);
		CODED.put(GLFW_KEY_RIGHT_ALT, java.awt.event.KeyEvent.VK_ALT);
		CODED.put(GLFW_KEY_LEFT_SUPER, java.awt.event.KeyEvent.VK_META);
		CODED.put(GLFW_KEY_RIGHT_SUPER, java.awt.event.KeyEvent.VK_META);
		CODED.put(GLFW_KEY_MENU, java.awt.event.KeyEvent.VK_CONTEXT_MENU);
		CODED.put(GLFW_KEY_INSERT, java.awt.event.KeyEvent.VK_INSERT);
		CODED.put(GLFW_KEY_HOME, java.awt.event.KeyEvent.VK_HOME);
		CODED.put(GLFW_KEY_END, java.awt.event.KeyEvent.VK_END);
		CODED.put(GLFW_KEY_PAGE_UP, java.awt.event.KeyEvent.VK_PAGE_UP);
		CODED.put(GLFW_KEY_PAGE_DOWN, java.awt.event.KeyEvent.VK_PAGE_DOWN);
		CODED.put(GLFW_KEY_CAPS_LOCK, java.awt.event.KeyEvent.VK_CAPS_LOCK);
		CODED.put(GLFW_KEY_NUM_LOCK, java.awt.event.KeyEvent.VK_NUM_LOCK);
		CODED.put(GLFW_KEY_SCROLL_LOCK, java.awt.event.KeyEvent.VK_SCROLL_LOCK);
		CODED.put(GLFW_KEY_PRINT_SCREEN, java.awt.event.KeyEvent.VK_PRINTSCREEN);
		CODED.put(GLFW_KEY_PAUSE, java.awt.event.KeyEvent.VK_PAUSE);
		for (int i = 0; i < 24; i++) {
			// F1 to F12, and then Java has the others elsewhere
			CODED.put(GLFW_KEY_F1 + i, i < 12 ? java.awt.event.KeyEvent.VK_F1 + i : java.awt.event.KeyEvent.VK_F13 + i - 12);
		}

		UNLOCKED.put(GLFW_KEY_KP_0, java.awt.event.KeyEvent.VK_INSERT);
		UNLOCKED.put(GLFW_KEY_KP_1, java.awt.event.KeyEvent.VK_END);
		UNLOCKED.put(GLFW_KEY_KP_2, java.awt.event.KeyEvent.VK_DOWN);
		UNLOCKED.put(GLFW_KEY_KP_3, java.awt.event.KeyEvent.VK_PAGE_DOWN);
		UNLOCKED.put(GLFW_KEY_KP_4, java.awt.event.KeyEvent.VK_LEFT);
		UNLOCKED.put(GLFW_KEY_KP_5, java.awt.event.KeyEvent.VK_CLEAR);
		UNLOCKED.put(GLFW_KEY_KP_6, java.awt.event.KeyEvent.VK_RIGHT);
		UNLOCKED.put(GLFW_KEY_KP_7, java.awt.event.KeyEvent.VK_HOME);
		UNLOCKED.put(GLFW_KEY_KP_8, java.awt.event.KeyEvent.VK_UP);
		UNLOCKED.put(GLFW_KEY_KP_9, java.awt.event.KeyEvent.VK_PAGE_UP);

		OTHERS.put(GLFW_KEY_ENTER, java.awt.event.KeyEvent.VK_ENTER);
		OTHERS.put(GLFW_KEY_KP_ENTER, java.awt.event.KeyEvent.VK_ENTER);
		OTHERS.put(GLFW_KEY_TAB, java.awt.event.KeyEvent.VK_TAB);
		OTHERS.put(GLFW_KEY_BACKSPACE, java.awt.event.KeyEvent.VK_BACK_SPACE);
		OTHERS.put(GLFW_KEY_ESCAPE, java.awt.event.KeyEvent.VK_ESCAPE);
		OTHERS.put(GLFW_KEY_DELETE, java.awt.event.KeyEvent.VK_DELETE);
		OTHERS.put(GLFW_KEY_APOSTROPHE, java.awt.event.KeyEvent.VK_QUOTE);
		OTHERS.put(GLFW_KEY_GRAVE_ACCENT, java.awt.event.KeyEvent.VK_BACK_QUOTE);
		OTHERS.put(GLFW_KEY_KP_DECIMAL, java.awt.event.KeyEvent.VK_DECIMAL);
		OTHERS.put(GLFW_KEY_KP_DIVIDE, java.awt.event.KeyEvent.VK_DIVIDE);
		OTHERS.put(GLFW_KEY_KP_MULTIPLY, java.awt.event.KeyEvent.VK_MULTIPLY);
		OTHERS.put(GLFW_KEY_KP_SUBTRACT, java.awt.event.KeyEvent.VK_SUBTRACT);
		OTHERS.put(GLFW_KEY_KP_ADD, java.awt.event.KeyEvent.VK_ADD);
		OTHERS.put(GLFW_KEY_KP_EQUAL, java.awt.event.KeyEvent.VK_EQUALS);
		for (int i = 0; i < 10; i++) {
			OTHERS.put(GLFW_KEY_KP_0 + i, java.awt.event.KeyEvent.VK_NUMPAD0 + i);
		}
	}

	private KeyCodes() {
	}

	/** Whether a key may have a character that depends on the keyboard's layout and other keys. */
	static boolean isTyped(int key) {
		return key == GLFW_KEY_UNKNOWN || key <= GLFW_KEY_WORLD_2 || key >= GLFW_KEY_KP_0 && key <= GLFW_KEY_KP_EQUAL && key != GLFW_KEY_KP_ENTER;
	}

	/** The code of a key that has a character. */
	static int code(int key, int scancode) {
		Integer other = OTHERS.get(key);
		if (other != null) {
			return other;
		}
		// Letters move around with the keyboard's layout, unlike GLFW's names for keys
		String name = key == GLFW_KEY_SPACE || key == GLFW_KEY_UNKNOWN ? null : glfwGetKeyName(key, scancode);
		if (name != null && name.length() == 1) {
			char c = Character.toUpperCase(name.charAt(0));
			if (c >= 'A' && c <= 'Z') {
				return c;
			}
		}
		return Math.max(key, 0);
	}

	/** The code of a key that has no character, or hasn't at the moment. */
	static int unlocked(int key) {
		return CODED.getOrDefault(key, UNLOCKED.getOrDefault(key, Math.max(key, 0)));
	}

	/** The character of a key that typed nothing, or CODED. */
	static char character(int key, int modifiers) {
		switch (key) {
			case GLFW_KEY_ENTER :
			case GLFW_KEY_KP_ENTER :
				return PConstants.ENTER;
			case GLFW_KEY_TAB :
				return PConstants.TAB;
			case GLFW_KEY_BACKSPACE :
				return PConstants.BACKSPACE;
			case GLFW_KEY_ESCAPE :
				return PConstants.ESC;
			case GLFW_KEY_DELETE :
			case GLFW_KEY_KP_DECIMAL :
				return PConstants.DELETE;
			default :
		}
		if (CODED.containsKey(key) || UNLOCKED.containsKey(key) || key < GLFW_KEY_SPACE || key > GLFW_KEY_GRAVE_ACCENT) {
			return PConstants.CODED;
		}
		if ((modifiers & GLFW_MOD_CONTROL) != 0 && key >= GLFW_KEY_A && key <= GLFW_KEY_Z) {
			return (char) (key - GLFW_KEY_A + 1); // a control character, as Java gives
		}
		return Character.toLowerCase((char) key);
	}
}
