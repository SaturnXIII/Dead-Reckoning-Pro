package nisargpatel.deadreckoning.vector;

/** Colours and line widths of the vector map, for the light and the dark theme. */
final class VectorStyle {

    /** Roads from the least to the most important: the order they are drawn in. */
    static final String[] ROADS = {"service", "raceway", "busway", "minor", "tertiary", "secondary", "primary",
            "trunk", "motorway"};

    private static final double[] ZOOMS = {5, 10, 14, 17, 20};

    final boolean dark;
    final int land, water, building, buildingEdge, casing, path, cycle, track, rail, boundary, park, text, halo,
            waterText, natureText;

    VectorStyle(boolean dark) {
        this.dark = dark;
        land = dark ? 0xFF1D2227 : 0xFFF6F3EC;
        water = dark ? 0xFF16374C : 0xFFA9D3E9;
        building = dark ? 0xFF353C45 : 0xFFDED4C9;
        buildingEdge = dark ? 0xFF454D58 : 0xFFC9BCAE;
        casing = dark ? 0xFF14181C : 0xFFC4BCB1;
        path = dark ? 0xFFD0906A : 0xFFB5603A;
        cycle = dark ? 0xFF7FA3DC : 0xFF4A72BC;
        track = dark ? 0xFFA88A62 : 0xFFA07A48;
        rail = dark ? 0xFF7A828B : 0xFF8D8D8D;
        boundary = dark ? 0xFF9A82B5 : 0xFF9371AE;
        park = dark ? 0xFF3F6B45 : 0xFF86BA78;
        text = dark ? 0xFFE3E8EC : 0xFF33373B;
        halo = dark ? 0xE61A1E22 : 0xE6FFFFFF;
        waterText = dark ? 0xFF86BEDF : 0xFF2F6F98;
        natureText = dark ? 0xFFB9C98E : 0xFF6B4F2A;
    }

    /** 0 when this ground is not drawn. */
    int ground(String kind) {
        switch (kind) {
            case "wood": case "forest": return dark ? 0xFF22352A : 0xFFC9DFB9;
            case "grass": case "park": case "garden": return dark ? 0xFF26352A : 0xFFDCEBCD;
            case "farmland": return dark ? 0xFF24292A : 0xFFF0F0DC;
            case "sand": return dark ? 0xFF3A3628 : 0xFFF4E8C4;
            case "ice": return dark ? 0xFF3A4650 : 0xFFEDF6FB;
            case "rock": return dark ? 0xFF2D3033 : 0xFFE4DFD8;
            case "wetland": return dark ? 0xFF20353A : 0xFFD3E7DC;
            case "residential": case "suburb": case "neighbourhood": case "quarter":
                return dark ? 0xFF23282E : 0xFFEDE9E3;
            case "commercial": case "retail": return dark ? 0xFF2E2A2E : 0xFFF3E7E1;
            case "industrial": case "railway": case "quarry": return dark ? 0xFF2A2930 : 0xFFE9E4EB;
            case "school": case "university": case "college": case "kindergarten": case "library":
                return dark ? 0xFF302E28 : 0xFFF3ECD2;
            case "hospital": return dark ? 0xFF36282A : 0xFFF8E1E1;
            case "cemetery": return dark ? 0xFF25322B : 0xFFD2E2CA;
            case "pitch": case "playground": case "stadium": case "track": case "zoo": case "theme_park":
                return dark ? 0xFF27402E : 0xFFC5E3BF;
            default: return 0;
        }
    }

    int road(String kind) {
        switch (kind) {
            case "motorway": return dark ? 0xFFC07A42 : 0xFFF4A261;
            case "trunk": return dark ? 0xFFAF7F48 : 0xFFF8BD7C;
            case "primary": return dark ? 0xFF9C8450 : 0xFFFBD690;
            case "secondary": return dark ? 0xFF7E775A : 0xFFFFF0AE;
            default: return dark ? 0xFF515A65 : 0xFFFFFFFF;
        }
    }

    /** Width in dp on a 256 dp tile. */
    static float width(String kind, double zoom) {
        switch (kind) {
            case "motorway": return at(zoom, 0.7, 2.2, 6, 16, 42);
            case "trunk": return at(zoom, 0.6, 1.8, 5, 14, 38);
            case "primary": return at(zoom, 0.4, 1.5, 4.5, 13, 35);
            case "secondary": return at(zoom, 0.1, 1.0, 3.6, 11, 31);
            case "tertiary": return at(zoom, 0.1, 0.7, 3, 10, 28);
            case "minor": case "raceway": case "busway": return at(zoom, 0.1, 0.3, 2, 8.5, 25);
            case "service": return at(zoom, 0.1, 0.1, 0.9, 4.5, 14);
            case "path": case "track": return at(zoom, 0.3, 0.4, 0.9, 1.7, 3);
            case "waterway": return at(zoom, 0.4, 0.8, 1.4, 3, 6);
            default: return at(zoom, 0.4, 0.6, 1.1, 1.9, 3.2); // rails, boundaries...
        }
    }

    private static float at(double zoom, double... values) {
        if (zoom <= ZOOMS[0]) return (float) values[0];
        for (int i = 1; i < ZOOMS.length; i++) {
            if (zoom > ZOOMS[i]) continue;
            double t = (zoom - ZOOMS[i - 1]) / (ZOOMS[i] - ZOOMS[i - 1]);
            return (float) (values[i - 1] * Math.pow(values[i] / values[i - 1], t));
        }
        return (float) values[values.length - 1];
    }
}
