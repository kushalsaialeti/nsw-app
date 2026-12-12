package com.navyasree.nsw.engine;

/** Everything the user can tune for one conversion. Defaults are tuned to
 *  look like a premium colour photo-stitch at about A3 size. */
public class Settings {
    /** Finished design width in millimetres (height follows the photo). */
    public double widthMm = 400;
    /** Number of thread colours including the background thread; 0 = the engine decides from the photo. */
    public int colors = 0;
    /** Range and target for the automatic colour count (mean colour error, CIE ΔE). */
    public int autoMinColors = 4, autoMaxColors = 24;
    public double autoTargetDeltaE = 5.0;
    /** 1 = two-thread blend (v1.0), 2 = dithered density layers (v1.1+). */
    public int layerModel = 2;
    /** Length of the irregular dither segments along a row, mm (0 = whole-row dithering). */
    public double ditherSegMm = 1.0;
    /** Radius over which dithered thread shares are averaged, mm. */
    public double mixMm = 0.75;
    /** Replace the background with a plain light fill (needs a mask). */
    public boolean removeBackground = true;
    /** Background thread colour when the background is replaced (RGB). */
    public int backgroundRgb = 0xF3F0EB;
    /** Stitch the background at all. False leaves bare fabric around the people. */
    public boolean stitchBackground = true;
    /** Crop the design to the people (mask bounding box) plus this margin. */
    public boolean cropToSubject = false;
    public double cropMarginFraction = 0.06;

    /** Grid cell size used for colour analysis, mm. Smaller = more detail. */
    public double cellMm = 0.25;
    /** Spacing between fill rows of the base (full) layer, mm. */
    public double rowSpacingMm = 0.28;
    /** Spacing of rows in the blended top layers, mm (density is modulated on top). */
    public double topRowSpacingMm = 0.28;
    /** Nominal stitch length, mm. */
    public double stitchMm = 1.8;
    /** Shortest stitch written, mm (shorter ones are merged). */
    public double minStitchMm = 0.4;
    /** Moves shorter than this are sewn as travel stitches instead of jumps, mm. */
    public double connectMm = 3.5;
    /** Moves longer than this get a trim before the jump, mm. */
    public double trimMm = 8.0;
    /** Longest hidden travel run (sewn under areas a darker thread covers later), mm. */
    public double maxTravelMm = 60.0;
    /** Longest stretch a travel run may lie on top of stitches already sewn in the same colour, mm. */
    public double maxTravelOverSewnMm = 10.0;
    /** A thread may travel through its own blended area where its coverage is above this. */
    public double travelCoverage = 0.15;
    /** Widen the hidden-travel area by this many grid cells. */
    public int travelDilate = 3;
    /** Islands smaller than this are merged into their neighbours, mm². */
    public double minRegionMm2 = 3.5;
    /** Blended (top) islands must be this many times bigger than minRegionMm2. */
    public int topIslandFactor = 6;
    /** Majority-smoothing passes on the colour map. */
    public int smoothPasses = 2;
    /** Blending strength between the two nearest threads (0 = flat colours). */
    public double blend = 1.0;

    /** Image tweaks before conversion. */
    public double saturation = 1.06;
    public double contrast = 1.06;
    public double sharpen = 0.9;

    /** Lock stitches before trims and after jumps. */
    public boolean tieStitches = true;

    public Settings copy() {
        Settings s = new Settings();
        s.widthMm = widthMm; s.colors = colors; s.removeBackground = removeBackground;
        s.backgroundRgb = backgroundRgb; s.stitchBackground = stitchBackground;
        s.cropToSubject = cropToSubject; s.cropMarginFraction = cropMarginFraction;
        s.cellMm = cellMm; s.rowSpacingMm = rowSpacingMm; s.topRowSpacingMm = topRowSpacingMm;
        s.stitchMm = stitchMm; s.minStitchMm = minStitchMm; s.connectMm = connectMm;
        s.trimMm = trimMm; s.maxTravelMm = maxTravelMm; s.travelCoverage = travelCoverage; s.travelDilate = travelDilate; s.minRegionMm2 = minRegionMm2; s.blend = blend; s.topIslandFactor = topIslandFactor; s.smoothPasses = smoothPasses;
        s.saturation = saturation; s.contrast = contrast; s.sharpen = sharpen;
        s.tieStitches = tieStitches;
        s.autoMinColors = autoMinColors; s.autoMaxColors = autoMaxColors; s.autoTargetDeltaE = autoTargetDeltaE;
        s.maxTravelOverSewnMm = maxTravelOverSewnMm; s.layerModel = layerModel; s.mixMm = mixMm; s.ditherSegMm = ditherSegMm;
        return s;
    }
}
