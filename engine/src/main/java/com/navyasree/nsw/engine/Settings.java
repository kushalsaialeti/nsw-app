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
    /** Dithering may only mix the threads this close to each pixel's true colour (count). */
    public int ditherCandidates = 3;
    /** Random lightness noise added before dithering (ΔE units): blends neighbouring tones
     *  into each other so skin shades smoothly instead of in flat bands. */
    public double ditherNoise = 0.0;
    /** Width of a sewn 40-weight thread, mm (used to correct density for overlap). */
    public double threadWidthMm = 0.42;
    /** Use half-size tiles where the photo has fine detail. */
    public boolean adaptiveTiles = true;
    /** Edge strength (0..1) above which a tile counts as detail. */
    public double detailEdge = 0.35;
    /** Pull run ends in by this much in mosaic layers (stops thread spill darkening small tiles), mm. */
    public double runInsetMm = 0.05;
    /** Find spots no thread covers and patch them with stitches in their own thread. */
    public boolean fillGaps = true;
    /** Eyes, brows, nostrils and lips get their own finest treatment. */
    public boolean faceFeatures = true;
    public double skinSmoothMm = 1.5;
    public int faceShades = 6;
    public int featureShades = 3;
    public double featureShadeDeltaE = 7;
    /** 0: features are sewn as exact mosaic (no blending with neighbours), 2: blended like the rest. */
    public int featureMixPasses = 1;
    public double featureDensity = 1.0;
    public double lipBoost = 1.3;
    /** Share of a face highlight's rise above the skin that is kept (1 = all). */
    public double faceShine = 1.0;
    public double faceShadeDeltaE = 4;
    public double featureDark = 10, featureRed = 8, featureSharpen = 0;
    public double featureTileMm = 0.25, featureStitchMm = 1.3, featureMinRunMm = 0.45;
    /** How far a run end may be lengthened to close a seam, mm. */
    public double gapExtendMm = 0.25;
    /** Thread half-width used when checking coverage (fraction of thread width). */
    public double coverageWidth = 0.32;
    /** Shortest run of stitches kept in a blended/mosaic layer, mm. */
    public double minRunMm = 0.6;
    /** Mosaic tile size, mm: the photo is dithered on this grid so each tile is one thread
     *  (0 = dither on the fine grid). */
    public double tileMm = 1.0;
    /** Radius over which dithered thread shares are averaged, mm. */
    public double mixMm = 0.5;
    /** Replace the background with a plain light fill (needs a mask). */
    public boolean removeBackground = true;
    /** Background thread colour when the background is replaced (RGB). */
    public int backgroundRgb = 0xF3F0EB;
    /** Pick the background thread from the photo's own backdrop (light, soft tint). */
    public boolean autoBackground = true;
    /** Stitch the background at all. False leaves bare fabric around the people. */
    public boolean stitchBackground = true;
    /** Crop the design to the people (mask bounding box) plus this margin. */
    public boolean cropToSubject = true;
    public double cropMarginFraction = 0.03;

    /** Grid cell size used for colour analysis, mm. Smaller = more detail. */
    public double cellMm = 0.25;
    /** Spacing between fill rows of the base (full) layer, mm. */
    public double rowSpacingMm = 0.28;
    /** Spacing of rows in the blended top layers, mm (density is modulated on top). */
    public double topRowSpacingMm = 0.28;
    /** Nominal stitch length, mm. */
    public double stitchMm = 1.8;
    /** Shortest stitch written, mm (shorter ones are merged). */
    public double minStitchMm = 0.3;
    /** Moves shorter than this are sewn as travel stitches instead of jumps, mm. */
    public double connectMm = 3.5;
    /** Moves up to this length are always sewn straight (e.g. to the next row), mm. */
    public double freeTravelMm = 1.0;
    /** Longest move for which a hidden detour is searched, mm. */
    public double routeMaxMm = 40.0;
    /** How far a hidden detour may stray from the straight line, mm. */
    public double routeMarginMm = 8.0;
    /** Moves longer than this get a trim before the jump, mm. */
    public double trimMm = 8.0;
    /** Longest hidden travel run (sewn under areas a darker thread covers later), mm. */
    public double maxTravelMm = 60.0;
    /** Longest stretch a travel run may lie on top of stitches already sewn in the same colour, mm. */
    public double maxTravelOverSewnMm = 10.0;
    /** Travel counts as hidden under later threads only where they cover at least this share. */
    public double hiddenUnderLater = 0.8;
    /** A thread may travel through its own blended area where its coverage is above this. */
    public double travelCoverage = 0.3;
    /** Widen the hidden-travel area by this many grid cells. */
    public int travelDilate = 1;
    /** Islands smaller than this are merged into their neighbours, mm². */
    public double minRegionMm2 = 3.5;
    /** Groups of one thread smaller than this, with no other piece of that thread within
     *  half the trim distance, are folded into the threads around them, mm² (0 = off). */
    public double isolatedMm2 = 8.0;
    /** Such groups up to this size are also folded in when a bordering thread is within
     *  isolatedSimilarDE of theirs (the swap does not show), mm². */
    public double isolatedSimilarMm2 = 100.0;
    public double isolatedSimilarDE = 8.0;
    /** Blended (top) islands must be this many times bigger than minRegionMm2. */
    public int topIslandFactor = 6;
    /** Majority-smoothing passes on the colour map. */
    public int smoothPasses = 2;
    /** Blending strength between the two nearest threads (0 = flat colours). */
    public double blend = 1.0;

    /** Automatic photo enhancement (levels, midtone lift, vibrance) like a phone gallery's auto button. */
    public boolean autoEnhance = true;
    public double enhanceLift = 3.0;       // midtone lightness lift, L units
    public double enhanceVibrance = 0.50;  // extra chroma for clothes and jewellery
    public double shadowLift = 11.0;       // lightness added to dark tones (peak at L 30)
    public double darkChroma = 0.6;        // chroma of near-black tones
    public double whiteChroma = 0.5;
    public double tealToGreen = 25;        // degrees blue-teal is turned toward green
    public double foliageDarken = 18;      // L taken off leaf/flower greens
    /** Texture pass: patterned areas (brocade, garlands, jewellery) get sharpening and fine tiles. */
    public boolean textureBoost = true;
    public double textureSharpen = 0.9;
    public double textureStd = 7.0;        // local lightness spread (L) that counts as texture
    public boolean legacyVibrance = false;  // v1.4 vibrance formula (used for faces)
    public boolean faceGentleEnhance = true; // faces keep the gentle v1.4 enhancement       // chroma of near-white tones (keeps whites white)
    /** Extra threads for colour groups the palette misses (leaves, stones). */
    public int rescueColors = 2;
    public double rescueDeltaE = 14;
    public double rescueShare = 0.004;
    public double skinChroma = 0.78;       // skin chroma multiplier
    /** Faces: found automatically and stitched with extra care. */
    public boolean faceBoost = true;
    public double faceSharpen = 1.0;        // unsharp amount on face lightness
    public double faceLocalContrast = 0.25; // 4 mm local contrast on faces
    public double faceMaxLift = 3.0;
    public int faceMixPasses = 2;           // colour-mixing blur passes on faces (1 = lighter)        // sharpening may brighten face pixels by at most this (L)
    public double faceColorWeight = 0.6;    // extra weight of face pixels when choosing threads
    public double faceTileMm = 0.5;         // mosaic tile size on faces
    public double faceStitchMm = 1.3;       // stitch length on faces
    public double faceMinRunMm = 0.6;       // shortest run kept on faces
    public double faceInsetMm = 0.15;       // run ends pulled in on faces
    public double faceTravelOwn = 0.3;      // on faces, travel only where this thread's density is at least this
    /** Image tweaks before conversion. */
    public double saturation = 1.0;
    public double contrast = 1.0;
    public double sharpen = 0.4;

    /** Lock stitches before trims and after jumps. */
    public boolean tieStitches = true;

    public Settings copy() {
        Settings s = new Settings();
        s.widthMm = widthMm; s.colors = colors; s.removeBackground = removeBackground;
        s.backgroundRgb = backgroundRgb; s.autoBackground = autoBackground; s.stitchBackground = stitchBackground;
        s.cropToSubject = cropToSubject; s.cropMarginFraction = cropMarginFraction;
        s.cellMm = cellMm; s.rowSpacingMm = rowSpacingMm; s.topRowSpacingMm = topRowSpacingMm;
        s.stitchMm = stitchMm; s.minStitchMm = minStitchMm; s.connectMm = connectMm;
        s.trimMm = trimMm; s.freeTravelMm = freeTravelMm; s.routeMaxMm = routeMaxMm; s.routeMarginMm = routeMarginMm; s.hiddenUnderLater = hiddenUnderLater; s.maxTravelMm = maxTravelMm; s.travelCoverage = travelCoverage; s.travelDilate = travelDilate; s.minRegionMm2 = minRegionMm2; s.blend = blend; s.topIslandFactor = topIslandFactor; s.isolatedMm2 = isolatedMm2; s.isolatedSimilarMm2 = isolatedSimilarMm2; s.isolatedSimilarDE = isolatedSimilarDE; s.smoothPasses = smoothPasses;
        s.saturation = saturation; s.contrast = contrast; s.sharpen = sharpen;
        s.tieStitches = tieStitches;
        s.autoMinColors = autoMinColors; s.autoMaxColors = autoMaxColors; s.autoTargetDeltaE = autoTargetDeltaE;
        s.maxTravelOverSewnMm = maxTravelOverSewnMm; s.layerModel = layerModel; s.autoEnhance = autoEnhance; s.enhanceLift = enhanceLift; s.enhanceVibrance = enhanceVibrance; s.skinChroma = skinChroma; s.shadowLift = shadowLift; s.darkChroma = darkChroma; s.whiteChroma = whiteChroma; s.tealToGreen = tealToGreen; s.foliageDarken = foliageDarken; s.textureBoost = textureBoost; s.textureSharpen = textureSharpen; s.textureStd = textureStd; s.legacyVibrance = legacyVibrance; s.faceGentleEnhance = faceGentleEnhance; s.rescueColors = rescueColors; s.rescueDeltaE = rescueDeltaE; s.rescueShare = rescueShare; s.mixMm = mixMm; s.ditherNoise = ditherNoise; s.ditherCandidates = ditherCandidates; s.tileMm = tileMm; s.minRunMm = minRunMm; s.runInsetMm = runInsetMm; s.fillGaps = fillGaps; s.faceFeatures = faceFeatures; s.skinSmoothMm = skinSmoothMm; s.faceShades = faceShades; s.featureShades = featureShades; s.featureShadeDeltaE = featureShadeDeltaE; s.featureMixPasses = featureMixPasses; s.featureDensity = featureDensity; s.lipBoost = lipBoost; s.faceShine = faceShine; s.faceShadeDeltaE = faceShadeDeltaE; s.featureDark = featureDark; s.featureRed = featureRed; s.featureSharpen = featureSharpen; s.featureTileMm = featureTileMm; s.featureStitchMm = featureStitchMm; s.featureMinRunMm = featureMinRunMm; s.gapExtendMm = gapExtendMm; s.coverageWidth = coverageWidth; s.threadWidthMm = threadWidthMm; s.adaptiveTiles = adaptiveTiles; s.faceBoost = faceBoost; s.faceSharpen = faceSharpen; s.faceMaxLift = faceMaxLift; s.faceMixPasses = faceMixPasses; s.faceLocalContrast = faceLocalContrast; s.faceColorWeight = faceColorWeight; s.faceTileMm = faceTileMm; s.faceStitchMm = faceStitchMm; s.faceMinRunMm = faceMinRunMm; s.faceInsetMm = faceInsetMm; s.faceTravelOwn = faceTravelOwn; s.detailEdge = detailEdge; s.ditherSegMm = ditherSegMm;
        return s;
    }
}
