package app.jonaki.tools.phone

import java.net.URLEncoder

/** The links that open another app with something filled in: a route, a message or an email (D-218). */
internal object PhoneLinks {
    private val numberPattern = Regex("^\\+?[0-9]{3,15}$")

    /** Opens the route in Google Maps, or in the browser on a phone without it. */
    fun directions(place: String): String = "https://www.google.com/maps/dir/?api=1&destination=" + encode(place)

    /** Without a [number] the messages app asks the user for the contact. */
    fun sms(number: String?, text: String): String = "smsto:${number.orEmpty()}?body=${encode(text)}"

    /** WhatsApp wants the country code and no plus sign. Without a [number] it asks the user for the contact. */
    fun whatsApp(number: String?, text: String): String = "https://wa.me/${number.orEmpty().removePrefix("+")}?text=${encode(text)}"

    fun email(address: String?, subject: String, text: String): String =
        "mailto:${encode(address.orEmpty())}?subject=${encode(subject)}&body=${encode(text)}"

    /** "+880 1711-000000" as "+8801711000000"; null when it is not a phone number. */
    fun phoneNumber(text: String): String? =
        text.filterNot { character -> character in " -()." }.takeIf { number -> numberPattern.matches(number) }

    /** URLEncoder writes a space as "+", which mail and message apps would show as a plus sign. */
    private fun encode(text: String): String = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
