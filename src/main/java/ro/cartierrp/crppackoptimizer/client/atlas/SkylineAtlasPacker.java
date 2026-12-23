package ro.cartierrp.crppackoptimizer.client.atlas;

import java.util.ArrayList;
import java.util.List;

/**
 * 64px-aligned Skyline Bottom-Left (Skyline-BL) NPOT atlas bin packer.
 *
 * <p>Produces tightly packed non-power-of-two atlas dimensions aligned to
 * {@code max(64, 1 << mipLevel)}, reducing steady VRAM significantly compared
 * to power-of-two doubling while remaining deterministic and overflow-safe.</p>
 */
public final class SkylineAtlasPacker {
	public static final int DEFAULT_ALIGNMENT = 64;
	public static final String ITEMS_ATLAS_ID = "minecraft:textures/atlas/items.png";
	private static final String ITEMS_ATLAS_PATH = "textures/atlas/items.png";

	public record Rect(int id, int width, int height) {}

	public record Placement(int id, int x, int y) {}

	public record Result(boolean success, int width, int height, List<Placement> placements, int failingId) {}

	private SkylineAtlasPacker() {}

	/**
	 * Returns {@code true} for the items atlas, which must have power-of-two
	 * dimensions so sprite UV divisions ({@code texel / width}) remain exact in
	 * float32 without rounding error breaking shader face classification.
	 */
	public static boolean requiresPowerOfTwo(String atlasId) {
		if (atlasId == null || atlasId.isEmpty()) {
			return false;
		}
		return atlasId.equals(ITEMS_ATLAS_ID)
			|| atlasId.equals(ITEMS_ATLAS_PATH)
			|| atlasId.endsWith(":" + ITEMS_ATLAS_PATH);
	}

	/**
	 * Smallest power of two {@code >= value} (matching {@code Mth.smallestEncompassingPowerOfTwo}),
	 * clamped at {@code 1 << 30} to prevent signed integer overflow.
	 */
	public static int smallestEncompassingPowerOfTwo(int value) {
		if (value <= 1) {
			return Math.max(0, value);
		}
		int v = value - 1;
		v |= v >>> 1;
		v |= v >>> 2;
		v |= v >>> 4;
		v |= v >>> 8;
		v |= v >>> 16;
		return v < 0 ? (1 << 30) : v + 1;
	}

	public static int alignmentForMip(int mipLevel) {
		int mipAlign = mipLevel <= 0 ? 1 : (1 << Math.min(mipLevel, 10));
		return Math.max(DEFAULT_ALIGNMENT, mipAlign);
	}

	public static int alignUp(int value, int alignment) {
		if (value <= 0) {
			return 0;
		}
		int a = Math.max(1, alignment);
		int rem = value % a;
		return rem == 0 ? value : value + (a - rem);
	}

	/**
	 * Packs {@code rects} for {@code atlasId}, keeping tight NPOT Skyline-BL
	 * dimensions for most atlases and rounding {@code width}/{@code height} up
	 * to power-of-two for atlases where {@link #requiresPowerOfTwo(String)} is {@code true}.
	 */
	public static Result packForAtlas(String atlasId, List<Rect> rects, int maxWidth, int maxHeight, int alignment) {
		return pack(rects, maxWidth, maxHeight, alignment, requiresPowerOfTwo(atlasId));
	}

	/**
	 * Packs {@code rects} and optionally rounds the resulting storage dimensions
	 * up to the smallest encompassing power of two (clamped to {@code maxWidth x maxHeight}).
	 */
	public static Result pack(List<Rect> rects, int maxWidth, int maxHeight, int alignment, boolean roundToPowerOfTwo) {
		Result result = pack(rects, maxWidth, maxHeight, alignment);
		if (!roundToPowerOfTwo || !result.success()) {
			return result;
		}
		int width = Math.min(maxWidth, smallestEncompassingPowerOfTwo(result.width()));
		int height = Math.min(maxHeight, smallestEncompassingPowerOfTwo(result.height()));
		if (width == result.width() && height == result.height()) {
			return result;
		}
		return new Result(true, width, height, result.placements(), result.failingId());
	}

	/**
	 * Packs {@code rects} (expected to already be sorted in desired placement order,
	 * e.g. descending height then width) within {@code maxWidth x maxHeight}.
	 */
	public static Result pack(List<Rect> rects, int maxWidth, int maxHeight, int alignment) {
		if (rects.isEmpty()) {
			return new Result(true, 0, 0, List.of(), -1);
		}
		int align = Math.max(1, alignment);
		long totalArea = 0L;
		int maxRectW = 0;
		int maxRectH = 0;
		for (Rect r : rects) {
			if (r.width() > maxWidth || r.height() > maxHeight) {
				return new Result(false, 0, 0, List.of(), r.id());
			}
			totalArea += (long) r.width() * (long) r.height();
			if (r.width() > maxRectW) maxRectW = r.width();
			if (r.height() > maxRectH) maxRectH = r.height();
		}

		// Target a nearly square starting width with ~5% packing headroom, aligned to `align`.
		int idealSide = (int) Math.ceil(Math.sqrt(totalArea * 1.05));
		int candidateWidth = Math.min(maxWidth, Math.max(maxRectW, alignUp(idealSide, align)));
		if (candidateWidth <= 0) {
			candidateWidth = Math.min(maxWidth, alignUp(maxRectW, align));
		}

		// Try candidateWidth, expanding geometrically up to maxWidth if height overflows maxHeight.
		int lastFailingId = rects.get(0).id();
		while (true) {
			Attempt attempt = tryPackWithWidth(rects, candidateWidth, maxHeight);
			if (attempt.success) {
				int finalW = Math.min(maxWidth, alignUp(Math.max(attempt.usedWidth, 1), align));
				int finalH = Math.min(maxHeight, alignUp(Math.max(attempt.usedHeight, 1), align));
				return new Result(true, finalW, finalH, attempt.placements, -1);
			}
			lastFailingId = attempt.failingId;
			if (candidateWidth >= maxWidth) {
				return new Result(false, 0, 0, List.of(), lastFailingId);
			}
			int nextWidth = alignUp((int) Math.min((long) maxWidth, Math.max(candidateWidth + align, (long) candidateWidth * 5L / 4L)), align);
			candidateWidth = Math.min(maxWidth, Math.max(candidateWidth + 1, nextWidth));
		}
	}

	private static Attempt tryPackWithWidth(List<Rect> rects, int binWidth, int maxHeight) {
		List<Segment> skyline = new ArrayList<>(64);
		skyline.add(new Segment(0, 0, binWidth));

		List<Placement> placements = new ArrayList<>(rects.size());
		int usedWidth = 0;
		int usedHeight = 0;

		for (Rect rect : rects) {
			int rw = rect.width();
			int rh = rect.height();
			if (rw == 0 || rh == 0) {
				placements.add(new Placement(rect.id(), 0, 0));
				continue;
			}

			int bestIndex = -1;
			int bestX = 0;
			int bestY = Integer.MAX_VALUE;
			int bestTop = Integer.MAX_VALUE;
			int bestWaste = Integer.MAX_VALUE;

			int segCount = skyline.size();
			for (int i = 0; i < segCount; i++) {
				Segment seg = skyline.get(i);
				int x = seg.x;
				if (x + rw > binWidth) {
					break;
				}
				int y = seg.y;
				int widthLeft = rw;
				int j = i;
				int waste = 0;
				while (widthLeft > 0) {
					Segment cur = skyline.get(j);
					if (cur.y > y) {
						waste += (cur.y - y) * (rw - widthLeft);
						y = cur.y;
					} else if (cur.y < y) {
						waste += (y - cur.y) * Math.min(widthLeft, cur.width);
					}
					if (y + rh > maxHeight) {
						y = Integer.MAX_VALUE;
						break;
					}
					widthLeft -= cur.width;
					j++;
				}
				if (y == Integer.MAX_VALUE) {
					continue;
				}
				int top = y + rh;
				if (top < bestTop
					|| (top == bestTop && (y < bestY || (y == bestY && (waste < bestWaste || (waste == bestWaste && x < bestX)))))) {
					bestIndex = i;
					bestX = x;
					bestY = y;
					bestTop = top;
					bestWaste = waste;
				}
			}

			if (bestIndex < 0) {
				return Attempt.failure(rect.id());
			}

			placements.add(new Placement(rect.id(), bestX, bestY));
			int right = bestX + rw;
			int top = bestY + rh;
			if (right > usedWidth) usedWidth = right;
			if (top > usedHeight) usedHeight = top;

			addSkylineLevel(skyline, bestIndex, bestX, top, rw);
		}

		return Attempt.success(usedWidth, usedHeight, placements);
	}

	private static void addSkylineLevel(List<Segment> skyline, int index, int x, int topY, int width) {
		Segment inserted = new Segment(x, topY, width);
		skyline.add(index, inserted);

		int right = x + width;
		for (int i = index + 1; i < skyline.size(); i++) {
			Segment cur = skyline.get(i);
			if (cur.x < right) {
				int shrink = right - cur.x;
				if (cur.width <= shrink) {
					skyline.remove(i);
					i--;
				} else {
					cur.x += shrink;
					cur.width -= shrink;
					break;
				}
			} else {
				break;
			}
		}

		// Merge adjacent segments with identical height.
		for (int i = Math.max(0, index - 1); i < skyline.size() - 1; i++) {
			Segment a = skyline.get(i);
			Segment b = skyline.get(i + 1);
			if (a.y == b.y) {
				a.width += b.width;
				skyline.remove(i + 1);
				i--;
			}
		}
	}

	private static final class Segment {
		int x;
		int y;
		int width;

		Segment(int x, int y, int width) {
			this.x = x;
			this.y = y;
			this.width = width;
		}
	}

	private record Attempt(boolean success, int usedWidth, int usedHeight, List<Placement> placements, int failingId) {
		static Attempt success(int usedWidth, int usedHeight, List<Placement> placements) {
			return new Attempt(true, usedWidth, usedHeight, placements, -1);
		}

		static Attempt failure(int failingId) {
			return new Attempt(false, 0, 0, List.of(), failingId);
		}
	}
}
