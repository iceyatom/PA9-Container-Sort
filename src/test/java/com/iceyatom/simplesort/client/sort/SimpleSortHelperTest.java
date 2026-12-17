package com.iceyatom.simplesort.client.sort;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.iceyatom.simplesort.client.sort.SimpleSortHelper.Click;
import com.iceyatom.simplesort.client.sort.SimpleSortHelper.Plan;
import com.iceyatom.simplesort.client.sort.SimpleSortHelper.StackInfo;

/**
 * Tests for the Simple Sort click planner. Item keys are plain strings (the item's
 * name), so "alphabetical" here means plain string order, mirroring the in-game
 * ALPHABETICAL mode (display name, A–Z).
 */
class SimpleSortHelperTest {
	/** A–Z by name, larger stacks first for the same item — same shape as SortManager. */
	private static final Comparator<StackInfo> A_TO_Z = Comparator
			.comparing((StackInfo s) -> (String) s.key())
			.thenComparing(Comparator.comparingInt(StackInfo::count).reversed());

	private static StackInfo s(String name, int count) {
		return new StackInfo(name, count, 64);
	}

	private static StackInfo tool(String name) {
		return new StackInfo(name, 1, 1);
	}

	private static List<StackInfo> chest(int size, StackInfo... contents) {
		List<StackInfo> slots = new ArrayList<>();
		for (StackInfo c : contents) {
			slots.add(c);
		}
		while (slots.size() < size) {
			slots.add(StackInfo.EMPTY);
		}
		return slots;
	}

	/**
	 * Independently replays a plan with vanilla PICKUP rules, checks every click's
	 * recorded expectations, and returns the final slot contents.
	 */
	private static List<StackInfo> replay(List<StackInfo> start, List<Click> clicks) {
		List<StackInfo> slots = new ArrayList<>(start);
		StackInfo cursor = StackInfo.EMPTY;
		for (Click c : clicks) {
			StackInfo slot = slots.get(c.slot());
			assertTrue(slot.sameContents(c.expectedSlotBefore()), "slot expectation mismatch at " + c);
			assertTrue(cursor.sameContents(c.expectedCursorBefore()), "cursor expectation mismatch at " + c);
			if (c.button() == 0) {
				if (cursor.isEmpty()) {
					cursor = slot;
					slots.set(c.slot(), StackInfo.EMPTY);
				} else if (slot.isEmpty()) {
					slots.set(c.slot(), cursor);
					cursor = StackInfo.EMPTY;
				} else if (slot.key().equals(cursor.key())) {
					int moved = Math.min(slot.maxCount() - slot.count(), cursor.count());
					slots.set(c.slot(), new StackInfo(slot.key(), slot.count() + moved, slot.maxCount()));
					cursor = moved == cursor.count() ? StackInfo.EMPTY
							: new StackInfo(cursor.key(), cursor.count() - moved, cursor.maxCount());
				} else {
					slots.set(c.slot(), cursor);
					cursor = slot;
				}
			} else {
				assertFalse(cursor.isEmpty(), "right-click with empty cursor");
				int have = slot.isEmpty() ? 0 : slot.count();
				slots.set(c.slot(), new StackInfo(cursor.key(), have + 1, cursor.maxCount()));
				cursor = cursor.count() == 1 ? StackInfo.EMPTY
						: new StackInfo(cursor.key(), cursor.count() - 1, cursor.maxCount());
			}
		}
		assertTrue(cursor.isEmpty(), "plan leaves items on the cursor");
		return slots;
	}

	private static Map<Object, Integer> totals(List<StackInfo> slots) {
		Map<Object, Integer> t = new HashMap<>();
		for (StackInfo st : slots) {
			if (!st.isEmpty()) {
				t.merge(st.key(), st.count(), Integer::sum);
			}
		}
		return t;
	}

	private static void assertSameSlots(List<StackInfo> expected, List<StackInfo> actual) {
		assertEquals(expected.size(), actual.size());
		for (int i = 0; i < expected.size(); i++) {
			assertTrue(expected.get(i).sameContents(actual.get(i)),
					"slot " + i + ": expected " + expected.get(i) + " but was " + actual.get(i));
		}
	}

	private static void assertSortedAToZ(List<StackInfo> slots) {
		boolean seenEmpty = false;
		StackInfo prev = null;
		for (StackInfo st : slots) {
			if (st.isEmpty()) {
				seenEmpty = true;
				continue;
			}
			assertFalse(seenEmpty, "items after an empty slot: " + slots);
			if (prev != null) {
				assertTrue(A_TO_Z.compare(prev, st) <= 0, "not A-Z: " + prev + " before " + st);
			}
			prev = st;
		}
	}

	@Test
	void sortsChestAlphabeticallyWithEmptiesLast() {
		List<StackInfo> start = chest(27, StackInfo.EMPTY, s("stone", 64), s("apple", 5),
				StackInfo.EMPTY, s("dirt", 12), s("cobblestone", 30), s("bread", 3));
		Plan plan = SimpleSortHelper.computeSortPlan(start, true, A_TO_Z);
		assertNotNull(plan);
		List<StackInfo> result = replay(start, plan.clicks());
		assertSameSlots(plan.resultState(), result);
		assertSameSlots(chest(27, s("apple", 5), s("bread", 3), s("cobblestone", 30), s("dirt", 12),
				s("stone", 64)), result);
	}

	@Test
	void mergesPartialStacks() {
		List<StackInfo> start = chest(27, s("dirt", 32), s("sand", 40), s("dirt", 20), s("sand", 32));
		Plan plan = SimpleSortHelper.computeSortPlan(start, true, A_TO_Z);
		assertNotNull(plan);
		List<StackInfo> result = replay(start, plan.clicks());
		// 32 + 20 -> 52; 40 + 32 -> 64 + 8
		assertSameSlots(chest(27, s("dirt", 52), s("sand", 64), s("sand", 8)), result);
	}

	@Test
	void mergeCanBeDisabled() {
		List<StackInfo> start = chest(27, s("dirt", 20), s("apple", 1), s("dirt", 32));
		Plan plan = SimpleSortHelper.computeSortPlan(start, false, A_TO_Z);
		assertNotNull(plan);
		assertSameSlots(chest(27, s("apple", 1), s("dirt", 32), s("dirt", 20)), replay(start, plan.clicks()));
	}

	@Test
	void distinctItemsWithSameNameAreNeverMerged() {
		// Keys stand in for "same item + same components"; an enchanted variant is a different key.
		record Key(String name, String extra) implements Comparable<Key> {
			public int compareTo(Key o) {
				return (name + extra).compareTo(o.name + o.extra);
			}
		}
		Comparator<StackInfo> order = Comparator.comparing(st -> (Key) st.key());
		List<StackInfo> start = chest(27,
				new StackInfo(new Key("book", ""), 10, 64),
				new StackInfo(new Key("book", "+sharpness"), 1, 1),
				new StackInfo(new Key("book", ""), 5, 64));
		Plan plan = SimpleSortHelper.computeSortPlan(start, true, order);
		assertNotNull(plan);
		List<StackInfo> result = replay(start, plan.clicks());
		assertSameSlots(chest(27, new StackInfo(new Key("book", ""), 15, 64),
				new StackInfo(new Key("book", "+sharpness"), 1, 1)), result);
	}

	@Test
	void alreadySortedContainerNeedsNoClicks() {
		List<StackInfo> start = chest(27, s("apple", 5), s("bread", 3), tool("diamond_pickaxe"), s("stone", 64));
		Plan plan = SimpleSortHelper.computeSortPlan(start, true, A_TO_Z);
		assertNotNull(plan);
		assertEquals(0, plan.clicks().size());
	}

	@Test
	void resortingIsANoOp() {
		List<StackInfo> start = chest(54, s("zinc", 9), s("apple", 2), tool("bow"), s("apple", 63), s("melon", 7));
		Plan first = SimpleSortHelper.computeSortPlan(start, true, A_TO_Z);
		assertNotNull(first);
		Plan second = SimpleSortHelper.computeSortPlan(first.resultState(), true, A_TO_Z);
		assertNotNull(second);
		assertEquals(0, second.clicks().size());
	}

	@Test
	void undoRestoresOriginalIncludingSplitStacks() {
		List<StackInfo> original = chest(27, s("dirt", 32), s("sand", 40), StackInfo.EMPTY, s("dirt", 20),
				tool("shears"), s("sand", 32));
		Plan sort = SimpleSortHelper.computeSortPlan(original, true, A_TO_Z);
		assertNotNull(sort);
		List<StackInfo> sorted = replay(original, sort.clicks());
		Plan undo = SimpleSortHelper.computeRestorePlan(sorted, original);
		assertNotNull(undo);
		assertSameSlots(original, replay(sorted, undo.clicks()));
	}

	@Test
	void undoRefusesWhenContentsChanged() {
		List<StackInfo> original = chest(27, s("dirt", 10), s("apple", 3));
		List<StackInfo> changed = chest(27, s("apple", 3), s("dirt", 9));
		assertNull(SimpleSortHelper.computeRestorePlan(changed, original));
	}

	@Test
	void randomizedContainersSortSafelyAndUndoExactly() {
		String[] names = {"apple", "bread", "cobblestone", "dirt", "emerald", "feather", "gravel", "hay"};
		Random rnd = new Random(42);
		int sorted = 0;
		for (int iter = 0; iter < 3000; iter++) {
			int size = rnd.nextBoolean() ? 27 : 54;
			double fill = 0.2 + rnd.nextDouble() * 0.6;
			List<StackInfo> start = new ArrayList<>();
			for (int i = 0; i < size; i++) {
				if (rnd.nextDouble() < fill) {
					String n = names[rnd.nextInt(names.length)];
					start.add(rnd.nextInt(10) == 0 ? tool(n + "_tool") : s(n, 1 + rnd.nextInt(64)));
				} else {
					start.add(StackInfo.EMPTY);
				}
			}
			Plan plan = SimpleSortHelper.computeSortPlan(start, true, A_TO_Z);
			assertNotNull(plan, "no plan for a container with free slots: " + start);
			List<StackInfo> result = replay(start, plan.clicks());
			assertSameSlots(plan.resultState(), result);
			assertEquals(totals(start), totals(result), "item totals changed");
			assertSortedAToZ(result);
			Plan again = SimpleSortHelper.computeSortPlan(result, true, A_TO_Z);
			assertNotNull(again);
			assertEquals(0, again.clicks().size(), "re-sort should be a no-op");
			Plan undo = SimpleSortHelper.computeRestorePlan(result, start);
			assertNotNull(undo, "undo failed for " + start);
			assertSameSlots(start, replay(result, undo.clicks()));
			sorted++;
		}
		assertEquals(3000, sorted);
	}
}
