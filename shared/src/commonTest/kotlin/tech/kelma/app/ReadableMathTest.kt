package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadableMathTest {
    @Test
    fun commonFormulasReadLikeTheTypesetOnes() {
        assertEquals("√144 =", "\\(\\sqrt{144} =\\)".withReadableMath())
        assertEquals("d/dx(3x² + 2x)", "\\(\\dfrac{d}{dx}\\left(3x^2 + 2x\\right)\\)".withReadableMath())
        assertEquals("∫₀¹ x² dx", "\\(\\displaystyle\\int_0^1 x^2\\,dx\\)".withReadableMath())
        assertEquals("⅓", "\\(\\tfrac{1}{3}\\)".withReadableMath())
        assertEquals("A = πr²", "\\(A = \\pi r^2\\)".withReadableMath())
        assertEquals("6.022 × 10²³ per mole", "\\(6.022 \\times 10^{23}\\) per mole".withReadableMath())
    }

    @Test
    fun textAroundTheMathsStaysAsWritten() {
        assertEquals("Area of a circle", "Area of a circle".withReadableMath())
        assertEquals("If x = 2, then x² = 4.", "If \\(x = 2\\), then \\[x^2 = 4\\].".withReadableMath())
    }

    @Test
    fun scriptsFractionsAndRoots() {
        assertEquals("xⁿ⁺¹", readableTex("x^{n+1}"))
        assertEquals("aᵢⱼ", readableTex("a_{ij}"))
        assertEquals("e^(iπ)", readableTex("e^{i\\pi}"))
        assertEquals("(a+b)/2", readableTex("\\frac{a+b}{2}"))
        assertEquals("(a + b)/2", readableTex("\\frac{a + b}{2}"))
        assertEquals("∛x", readableTex("\\sqrt[3]{x}"))
        assertEquals("√(x + 1)", readableTex("\\sqrt{x + 1}"))
        assertEquals("f′(x)", readableTex("f'(x)"))
        assertEquals("−1", readableTex("-1"))
    }

    @Test
    fun namedSymbolsAndOperators() {
        assertEquals("ℝⁿ", readableTex("\\mathbb{R}^n"))
        assertEquals("sin θ + cos(θ)", readableTex("\\sin\\theta + \\cos(\\theta)"))
        assertEquals("log₂ n", readableTex("\\log_2 n"))
        assertEquals("∑ᵢ₌₁ⁿ i", readableTex("\\sum_{i=1}^{n} i"))
        assertEquals("v⃗", readableTex("\\vec{v}"))
        assertEquals("{1, 2} ⊂ ℕ", readableTex("\\{1, 2\\} \\subset \\mathbb{N}"))
        assertEquals("m/s", readableTex("\\text{m/s}"))
        assertEquals("a b; c d", readableTex("\\begin{pmatrix} a & b \\\\ c & d \\end{pmatrix}"))
        assertEquals("|x|", readableTex("\\left| x \\right|").replace(" ", ""))
        assertEquals("unknown", readableTex("\\unknown"))
    }
}
