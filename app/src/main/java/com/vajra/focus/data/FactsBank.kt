package com.vajra.focus.data

import kotlin.random.Random

object FactsBank {

    data class FactItem(
        val english: String,
        val hinglish: String
    )

    private val facts = listOf(
        FactItem(
            english = "Sunlight takes about 8 minutes and 20 seconds to reach Earth.",
            hinglish = "Suraj ki roshni ko Earth tak pahunchne mein lagbhag 8 minute 20 second lagte hain."
        ),
        FactItem(
            english = "Venus spins backwards compared to most planets, so the Sun rises in the west there.",
            hinglish = "Venus zyada tar planets se ulta ghoomta hai, isliye wahan Suraj west se ugta hai."
        ),
        FactItem(
            english = "A single day on Venus is longer than a full year on Venus.",
            hinglish = "Venus par ek din uske ek poore saal se bhi bada hota hai."
        ),
        FactItem(
            english = "Sealed honey can last for thousands of years without spoiling because of low moisture and high acidity.",
            hinglish = "Band rakha hua shahad (honey) hazaron saal tak kharab nahi hota."
        ),
        FactItem(
            english = "An octopus has three hearts — two pump blood to the gills and one to the rest of the body.",
            hinglish = "Octopus ke teen dil hote hain — do gills ke liye aur ek baaki body ke liye."
        ),
        FactItem(
            english = "Sound travels about four times faster in water than in air.",
            hinglish = "Awaaz paani mein hawa ke mukable lagbhag 4 guna tez chalti hai."
        ),
        FactItem(
            english = "A teaspoon of neutron star matter would weigh billions of tons on Earth.",
            hinglish = "Neutron star ka sirf ek chammach matter Earth par arabon ton bhari hoga."
        ),
        FactItem(
            english = "Sharks have existed in Earth's oceans for over 400 million years — longer than trees.",
            hinglish = "Sharks Earth par 40 crore saal se zyada se hain — pedon (trees) se bhi purani."
        ),
        FactItem(
            english = "A lightning bolt heats the air around it to about 30,000°C — hotter than the Sun's surface.",
            hinglish = "Bijli (lightning) aas-paas ki hawa ko lagbhag 30,000°C tak garam kar deti hai."
        ),
        FactItem(
            english = "The human brain is about 2% of body weight, yet uses around 20% of the body's energy.",
            hinglish = "Dimaag body weight ka sirf ~2% hota hai, par lagbhag 20% energy use karta hai."
        ),
        FactItem(
            english = "Olympus Mons on Mars is about 22 km tall — nearly 2.5 times Mount Everest.",
            hinglish = "Mars par Olympus Mons lagbhag 22 km ooncha hai — Mount Everest se kareeb 2.5 guna."
        ),
        FactItem(
            english = "One million seconds is about 11.5 days, while one billion seconds is nearly 31.7 years.",
            hinglish = "10 lakh (1 million) second ~11.5 din hote hain, par 1 billion second ~31.7 saal!"
        ),
        FactItem(
            english = "More than 1,300 Earths could fit inside Jupiter by volume.",
            hinglish = "Jupiter itna bada hai ki uske andar 1,300 se zyada Earth sama sakti hain."
        ),
        FactItem(
            english = "Saturn's average density is lower than liquid water.",
            hinglish = "Saturn ki average density paani se bhi kam hai."
        ),
        FactItem(
            english = "Dolphins sleep with one half of their brain at a time so they can stay alert and breathe.",
            hinglish = "Dolphins apne dimaag ka aadha hissa jagakar soti hain taaki saans le sakein."
        ),
        FactItem(
            english = "A year on Mercury is only about 88 Earth days long.",
            hinglish = "Mercury par ek saal sirf lagbhag 88 Earth days ka hota hai."
        ),
        FactItem(
            english = "The speed of light in a vacuum is exactly 299,792,458 meters per second.",
            hinglish = "Vacuum mein light ki speed exact 299,792,458 meter per second hoti hai."
        ),
        FactItem(
            english = "Earth's atmosphere is roughly 78% nitrogen and 21% oxygen.",
            hinglish = "Earth ke atmosphere mein lagbhag 78% nitrogen aur 21% oxygen hoti hai."
        ),
        FactItem(
            english = "Diamonds and pencil graphite are both made purely of carbon atoms arranged differently.",
            hinglish = "Heera (diamond) aur pencil ka graphite dono sirf carbon se bane hote hain."
        ),
        FactItem(
            english = "A single uncoiled strand of human DNA from one cell is about 2 meters long.",
            hinglish = "Sirf ek human cell ka DNA seedha khola jaye toh lagbhag 2 meter lamba hota hai."
        ),
        FactItem(
            english = "Blue whales are the largest animals known to have ever lived on Earth.",
            hinglish = "Blue whale Earth par jaana gaya sabse bada jaanwar hai."
        ),
        FactItem(
            english = "Tardigrades (water bears) can survive extreme temperatures, radiation, and even space vacuum.",
            hinglish = "Tardigrades (water bears) extreme thand, garmi, radiation aur space vacuum tak jhel lete hain."
        ),
        FactItem(
            english = "The Moon moves about 3.8 centimeters away from Earth every year.",
            hinglish = "Chaand har saal Earth se lagbhag 3.8 cm door ja raha hai."
        ),
        FactItem(
            english = "Outer space is silent because sound needs a medium like air or water to travel.",
            hinglish = "Space mein koi awaaz sunayi nahi deti kyunki sound ko hawa ya paani chahiye."
        ),
        FactItem(
            english = "Short breaks can help your brain replay and lock in what you just studied.",
            hinglish = "Chhote breaks dimaag ko abhi padhi hui cheez dohrane aur yaad rakhne mein madad karte hain."
        )
    )

    fun size(): Int = facts.size

    fun randomFact(hinglish: Boolean, excludeIndex: Int = -1): Pair<Int, String> {
        if (facts.size <= 1) return 0 to getFact(0, hinglish)
        var idx = Random.nextInt(facts.size)
        if (idx == excludeIndex) {
            idx = (idx + 1) % facts.size
        }
        return idx to getFact(idx, hinglish)
    }

    fun nextFact(currentIndex: Int, hinglish: Boolean): Pair<Int, String> {
        val nextIdx = normalizeIndex(currentIndex + 1)
        return nextIdx to getFact(nextIdx, hinglish)
    }

    fun getFact(index: Int, hinglish: Boolean): String {
        val item = facts[normalizeIndex(index)]
        return if (hinglish) item.hinglish else item.english
    }

    private fun normalizeIndex(index: Int): Int {
        val size = facts.size
        return ((index % size) + size) % size
    }
}
