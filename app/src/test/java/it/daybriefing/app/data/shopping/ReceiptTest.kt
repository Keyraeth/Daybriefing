package it.daybriefing.app.data.shopping

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptTest {
    /** Scontrino italiano tipico, già diviso in righe. */
    private val rows = listOf(
        "SUPERMERCATO ESEMPIO S.P.A.",
        "Via Roma 1 - Milano",
        "P.IVA 01234567890",
        "DOCUMENTO COMMERCIALE",
        "di vendita o prestazione",
        "DESCRIZIONE IVA PREZZO(€)",
        "LATTE PS GRANAROLO 1L 4% 1,29",
        "PANE CASERECCIO 10% 2,10",
        "2 x 0,89",
        "BISCOTTI FROLLINI 10% 1,78",
        "MOZZ.FIORDILATTE 125G 4% 0,99",
        "SCONTO -0,20",
        "CARTA IGIENICA 4 ROTOLI 22% 3,49",
        "SUBTOTALE 9,45",
        "TOTALE COMPLESSIVO 9,45",
        "PAGAMENTO ELETTRONICO 9,45",
        "di cui IVA 0,98",
    )

    /** ">" davanti = riga rientrata (sullo scontrino comincia con uno spazio). */
    private fun parse(rows: List<String>) =
        ReceiptParser.parse(rows.map { if (it.startsWith(">")) ReceiptRow(it.drop(1), indented = true) else ReceiptRow(it) })

    @Test fun readsProductsPricesDiscountsAndTotal() {
        val r = parse(rows)
        assertEquals(
            listOf(
                ReceiptLine("LATTE PS GRANAROLO 1L", 129),
                ReceiptLine("PANE CASERECCIO", 210),
                ReceiptLine("BISCOTTI FROLLINI", 178),
                ReceiptLine("MOZZ.FIORDILATTE 125G", 79),
                ReceiptLine("CARTA IGIENICA 4 ROTOLI", 349),
            ),
            r.lines,
        )
        assertEquals(945L, r.totalCents)
    }

    @Test fun nameAndPriceOnTheSameHeightBecomeOneRow() {
        val boxes = listOf(
            TextBox("TOTALE", 10, 300, 120, 330),
            TextBox("LATTE PS 1L", 10, 100, 200, 130),
            TextBox("1,29", 600, 104, 680, 132),
            TextBox("PANE", 10, 150, 90, 180),
            TextBox("2,10", 602, 148, 680, 178),
        )
        assertEquals(listOf("LATTE PS 1L 1,29", "PANE 2,10", "TOTALE"), ReceiptParser.rows(boxes).map { it.text })
    }

    @Test fun aRowStartingFurtherRightIsIndented() {
        // Caratteri larghi 18 px: "VELI" comincia 14 px più a destra della riga sopra, "5" allineato.
        val boxes = listOf(
            TextBox("DECO'ASCIUGATUTTO 2 ROT.2", 328, 100, 778, 130),
            TextBox("VELI", 342, 140, 414, 170), TextBox("1,79", 1100, 141, 1180, 171),
            TextBox("DECO'WAFER VANIGLIA GR.17", 329, 180, 779, 210),
            TextBox("5", 330, 220, 348, 250),
        )
        assertEquals(listOf(false, true, false, false), ReceiptParser.rows(boxes).map { it.indented })
    }

    /** Scontrino vero (Decò): i nomi vanno a capo a 25 caratteri, codice IVA "VI*" prima del prezzo. */
    @Test fun namesThatWrapOntoThePriceRowAreJoined() {
        val r = parse(listOf(
            "DOCUMENTO COMMERCIALE", "di vendita o prestazione", "DESCRIZIONE IVA Prezzo(€)",
            "Carta N.: 0430004325081", "CLIENTE FIDELITY",
            "*OFF*ISOSTAD HIGH PROTEIN", ">V.R.F.G55 VI* 1,89", "Sconto Val VI* -0,20",
            "*OFF*PESOFORMA EXT.PROTEI", "N C.P.G27 VI* 1,35", "Sconto Val VI* -0,16",
            "DECO'ASCIUGATUTTO 2 ROT.2", ">VELI VI* 1,79",
            "DECO'WAFER VANIGLIA GR.17", "5 VI* 1,05",
            ">6 PZ_X E. 0,30",
            "RUSCELLA ACQUA NATURALE L", "T.2 VI* 1,80",
            "MARE APERTO TON.FILO OLIO", ">60X3 VI* 2,00",
            "DECO'PATATE SPICCHI GR.60", "0 VI* 1,65",
            "DECO'CRACKERS SALATI GR.5", "00# VI* 1,55",
            "DECO'BASTONCINI VERDURA G", ".300 VI* 1,45",
            ">2 PZ x E. 1,19",
            "PANAPESCA MERLUZZETTI GR.", "100 VI* 2,38",
            "DECO'TONICA LEMON LT.1 VI* 0,59",
            "STAR SAIKEBON BUSTA POL.G", "R.79# VI* 1,90",
            "DECO'ORECCHIETTE FRESCHE", "GR500 VI* 1,15",
            "DECO'COTOLETTA DI POLLO 5", "8147 VI* 1,75",
            "DECO'PANINI MEGABURGER X4", ">G300 VI* 0,95",
            "DECO'PANCETTA AFFUM.CUB.G", "R 200 VI* 1,59",
            "SUBTOTALE 20,58",
            "SCONTO FIDELITY -0,36", // sull'intera spesa: non tocca l'ultimo prodotto
            "TOTALE COMPLESSIVO 20,22",
        ))
        assertEquals(
            listOf(
                ReceiptLine("ISOSTAD HIGH PROTEIN V.R.F.G55", 169),
                ReceiptLine("PESOFORMA EXT.PROTEIN C.P.G27", 119),
                ReceiptLine("DECO'ASCIUGATUTTO 2 ROT.2 VELI", 179),
                ReceiptLine("DECO'WAFER VANIGLIA GR.175", 105),
                ReceiptLine("RUSCELLA ACQUA NATURALE LT.2", 180),
                ReceiptLine("MARE APERTO TON.FILO OLIO 60X3", 200),
                ReceiptLine("DECO'PATATE SPICCHI GR.600", 165),
                ReceiptLine("DECO'CRACKERS SALATI GR.500", 155),
                ReceiptLine("DECO'BASTONCINI VERDURA G.300", 145),
                ReceiptLine("PANAPESCA MERLUZZETTI GR.100", 238),
                ReceiptLine("DECO'TONICA LEMON LT.1", 59),
                ReceiptLine("STAR SAIKEBON BUSTA POL.GR.79", 190),
                ReceiptLine("DECO'ORECCHIETTE FRESCHE GR500", 115),
                ReceiptLine("DECO'COTOLETTA DI POLLO 58147", 175),
                ReceiptLine("DECO'PANINI MEGABURGER X4 G300", 95),
                ReceiptLine("DECO'PANCETTA AFFUM.CUB.GR 200", 159),
            ),
            r.lines,
        )
        assertEquals(2022L, r.totalCents)
        assertEquals(1.0, ReceiptMatcher.score("Patate", r.lines[6].text), 0.0)
    }

    /** Errori veri della lettura dello stesso scontrino: segni in più, pezzi persi, lettere a caso. */
    @Test fun readingMistakesDoNotEndUpInTheNames() {
        val r = parse(listOf(
            "MARE APERTO TON.FILO OLIO", ">60X3 VI* C2,00",
            "DECO'PATATE SPICCHI GR.60", ">VI* 1,65",
            "DECO'ASCIUGATUT TO 2 ROT.2", ">VELI , VI* 1,79",
            ">2 PZ xE.0,95 olofe ohsl",
            "STAR SAIKEBON BUSTA MANZ0", ">GR79 1,90",
        ))
        assertEquals(
            listOf(
                ReceiptLine("MARE APERTO TON.FILO OLIO 60X3", 200),
                ReceiptLine("DECO'PATATE SPICCHI GR.60", 165),
                ReceiptLine("DECO'ASCIUGATUT TO 2 ROT.2 VELI", 179),
                ReceiptLine("STAR SAIKEBON BUSTA MANZ0 GR79", 190),
            ),
            r.lines,
        )
    }

    /** Una riga con solo il codice IVA sopra il prezzo: prima la lettura intera andava in errore. */
    @Test fun aRowWithOnlyTheVatCodeIsNotAPieceOfTheName() {
        val r = parse(listOf("PATATE FRESCHE", "VI*", "GR500 1,65", "TOTALE 1,65"))
        assertEquals(1, r.lines.size)
        assertEquals(165L, r.lines[0].cents)
        assertEquals(true, r.lines[0].text.startsWith("PATATE FRESCHE"))
    }

    /**
     * Colonna dell'IVA con una lettera sola prima del prezzo (collaudo giro 10, visto durante 12.17): la lettera restava
     * nel nome. Si toglie solo se la hanno quasi tutte le righe; una lettera sola su una riga è parte del nome.
     */
    @Test fun aSingleVatLetterColumnIsNotPartOfTheName() {
        val r = parse(listOf("MOZZARELLA FIOR DI LATTE B 1,85", "UOVA FRESCHE CAT.A X6 A 2,10", "PANE COMUNE B 1,20", "TOTALE 5,15"))
        assertEquals(
            listOf(
                ReceiptLine("MOZZARELLA FIOR DI LATTE", 185),
                ReceiptLine("UOVA FRESCHE CAT.A X6", 210),
                ReceiptLine("PANE COMUNE", 120),
            ),
            r.lines,
        )
        val single = parse(listOf("VITAMINA C 3,50", "PANE COMUNE 1,20", "LATTE 1,10", "TOTALE 5,80"))
        assertEquals("VITAMINA C", single.lines[0].text)
    }

    /** Prezzo letto con uno spazio dopo la virgola («2, 20»): prima il prodotto spariva dalla lettura (giro 10, 12.17). */
    @Test fun aSpaceAfterTheDecimalCommaKeepsTheProduct() {
        val r = parse(listOf("PASTA SPAGHETTI 2, 20", "LATTE 1,10", "TOTALE 3,30"))
        assertEquals(listOf(ReceiptLine("PASTA SPAGHETTI", 220), ReceiptLine("LATTE", 110)), r.lines)
        assertEquals(330L, r.totalCents)
        // Le righe della quantità con lo stesso spazio restano righe della quantità, non prodotti (dal revisore).
        val q = parse(listOf("6 PZ x E. 0, 30", "UOVA FRESCHE 1,80", "0,350 kg x 12, 90", "PROSCIUTTO 4,52", "TOTALE 6,32"))
        assertEquals(listOf(ReceiptLine("UOVA FRESCHE", 180), ReceiptLine("PROSCIUTTO", 452)), q.lines)
    }

    /**
     * Righe vere lette dalle foto degli scontrini di prova (collaudo giro 11, test 9.5): virgola letta come spazio
     * («2 49») e «i» al posto di «1» («i,80»). Prima il prodotto finiva nel nome di quello sotto o spariva; ora, se il
     * totale non torna, si rilegge tollerando questi errori e si tiene la lettura solo se il totale torna.
     */
    @Test fun priceReadingMistakesAreFixedWhenTheTotalAgrees() {
        val one = parse(listOf(
            "LATTE INTERO 1L B 1,10", "PANE COMUNE B 1,85", "UOVA FRESCHE X6 A 2,10", "MELE GOLDEN B 2 49",
            "CAFFE MACINATO A 3, 99", "BISCOTTI FROLLINI A 2, 49", "TOTALE COMPLESSIVO 14,02",
        ))
        assertEquals(
            listOf(
                ReceiptLine("LATTE INTERO 1L", 110), ReceiptLine("PANE COMUNE", 185), ReceiptLine("UOVA FRESCHE X6", 210),
                ReceiptLine("MELE GOLDEN", 249), ReceiptLine("CAFFE MACINATO", 399), ReceiptLine("BISCOTTI FROLLINI", 249),
            ),
            one.lines,
        )
        assertEquals(1402L, one.totalCents)
        val two = parse(listOf(
            "VITAMINA C 4,90", "ACQUA NATURALE i,80", "PASTA PENNE 0,89", "RISO ARBORIO 2,35", "DETERSIVO PIATII 1,99",
            "TOTALE COMPLESSIVO 11, 93",
        ))
        assertEquals(
            listOf(
                ReceiptLine("VITAMINA C", 490), ReceiptLine("ACQUA NATURALE", 180), ReceiptLine("PASTA PENNE", 89),
                ReceiptLine("RISO ARBORIO", 235), ReceiptLine("DETERSIVO PIATII", 199),
            ),
            two.lines,
        )
        // Se anche così il totale non torna, resta la lettura normale: un nome che finisce con dei numeri non diventa
        // un prodotto per caso.
        val other = parse(listOf("BIRRA BIONDA X 6 33", "LATTE 1,10", "TOTALE 9,99"))
        assertEquals(listOf(ReceiptLine("BIRRA BIONDA X 6 33 LATTE", 110)), other.lines)
    }

    @Test fun englishReceiptsWorkToo() {
        val r = parse(listOf("MILK 2L 1.45", "BREAD 0.95 A", "SUBTOTAL 2.40", "TOTAL 2.40", "CARD 2.40"))
        assertEquals(listOf(ReceiptLine("MILK 2L", 145), ReceiptLine("BREAD", 95)), r.lines)
        assertEquals(240L, r.totalCents)
    }

    @Test fun abbreviationsOnTheReceiptMatchTheListItems() {
        assertEquals(1.0, ReceiptMatcher.score("Mozzarella", "MOZZ.FIORDILATTE 125G"), 0.0)
        assertEquals(1.0, ReceiptMatcher.score("Carta igienica", "CARTA IGIENICA 4 ROTOLI"), 0.0)
        assertEquals(1.0, ReceiptMatcher.score("Biscotti", "BISCOTI FROLLINI"), 0.0) // una lettera persa nella lettura
        assertEquals(0.5, ReceiptMatcher.score("Latte di soia", "LATTE PS GRANAROLO 1L"), 0.0)
        assertEquals(0.0, ReceiptMatcher.score("Uova", "PANE CASERECCIO"), 0.0)
        // "S/LATT." = senza lattosio: non è latte.
        assertEquals(0.0, ReceiptMatcher.score("Latte", "DECO'FORM. SPALMAB.S/LATT.GR150"), 0.0)
        assertEquals(0.0, ReceiptMatcher.score("Glutine", "PASTA SENZA GLUTINE"), 0.0)
        assertEquals(1.0, ReceiptMatcher.score("Formaggio senza lattosio", "FORMAGG.SPALMAB.S/LATT."), 0.0)
    }

    @Test fun clearMatchesAreSureUnclearOnesAreAskedExtrasAreProposed() {
        val lines = parse(rows).lines
        val items = listOf(1L to "Latte", 2L to "Pane", 3L to "Mozzarella", 4L to "Latte di soia", 5L to "Uova")
        val m = ReceiptMatcher.match(lines, items).associateBy { it.line.text }
        // "Latte" è tutto nella riga, "Latte di soia" solo a metà: sicuro sul primo.
        assertEquals(MatchKind.SURE, m.getValue("LATTE PS GRANAROLO 1L").kind)
        assertEquals(1L, m.getValue("LATTE PS GRANAROLO 1L").itemId)
        assertEquals(2L, m.getValue("PANE CASERECCIO").itemId)
        assertEquals(3L, m.getValue("MOZZ.FIORDILATTE 125G").itemId)
        // Non in lista: si chiede se aggiungerli.
        assertEquals(MatchKind.EXTRA, m.getValue("BISCOTTI FROLLINI").kind)
        assertEquals(MatchKind.EXTRA, m.getValue("CARTA IGIENICA 4 ROTOLI").kind)
    }

    @Test fun twoItemsFullyInTheSameLineAreADoubt() {
        val lines = listOf(ReceiptLine("YOGURT GRECO FRAGOLA", 150))
        val m = ReceiptMatcher.match(lines, listOf(1L to "Yogurt", 2L to "Yogurt greco")).single()
        assertEquals(MatchKind.DOUBT, m.kind)
        assertTrue(m.candidates.containsAll(listOf(1L, 2L)))
    }

    @Test fun anItemTakenByASureLineIsOnlyACandidateElsewhere() {
        val lines = listOf(ReceiptLine("LATTE INTERO", 129), ReceiptLine("LATTE INTERO", 129))
        val m = ReceiptMatcher.match(lines, listOf(1L to "Latte"))
        assertEquals(MatchKind.SURE, m[0].kind)
        assertEquals(MatchKind.DOUBT, m[1].kind)
        assertEquals(listOf(1L), m[1].candidates)
    }
}
