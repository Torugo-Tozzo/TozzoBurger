package uk.tozzo.app.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PrinterTextTest {
    @Test
    fun `accents go and their letters stay`() {
        assertEquals("Pao de acucar, as 10h", PrinterText.plain("Pão de açúcar, às 10h"))
        assertEquals("AEIOU aeiou CcNn", PrinterText.plain("ÁÊÍÕÜ áêíõü ÇçÑñ"))
        // The same letters typed as a letter plus a combining accent.
        assertEquals("Joao", PrinterText.plain("Joa\u0303o"))
    }

    @Test
    fun `symbols become their ASCII form`() {
        assertEquals("R$ 5,00", PrinterText.plain("R$\u00a05,00"))
        assertEquals("1a 2o 5o 1/2 ...", PrinterText.plain("1ª 2º 5° ½ …"))
        assertEquals("\"X\" d'agua - 2x *", PrinterText.plain("“X” d’água – 2× •"))
    }

    @Test
    fun `plain text and printer commands do not change`() {
        val text = "\u001b!0\u001bE\u0001Total: 10\u001b!\u0000\n"
        assertEquals(text, PrinterText.plain(text))
    }

    @Test
    fun `what has no equivalent is a question mark or nothing`() {
        assertEquals("Combo  ??", PrinterText.plain("Combo 🍔 汉堡"))
        assertEquals("Joao 汉堡 बर्गर", PrinterText.plain("João 汉堡 बर्गर", keepOtherScripts = true))
    }
}
