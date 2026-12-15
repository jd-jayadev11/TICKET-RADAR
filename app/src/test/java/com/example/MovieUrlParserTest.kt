package com.example

import com.example.model.SourcePlatform
import com.example.util.MovieUrlParser
import org.junit.Assert.assertEquals
import org.junit.Test

class MovieUrlParserTest {

    @Test
    fun `parses BookMyShow movie detail URL with city and event code`() {
        val shared = "Check out Interstellar on BookMyShow! https://in.bookmyshow.com/movies/chennai/interstellar-imax/ET00019066"
        val parsed = MovieUrlParser.parse(shared)

        assertEquals(SourcePlatform.BMS_PRIMARY, parsed.platform)
        assertEquals("Interstellar IMAX", parsed.movieTitle)
        assertEquals("chennai", parsed.citySlug)
        assertEquals("ET00019066", parsed.eventCode)
    }

    @Test
    fun `parses BookMyShow buytickets URL with date code`() {
        val url = "https://in.bookmyshow.com/buytickets/coolie-chennai/movie-chen-ET00395817-MT/20261218"
        val parsed = MovieUrlParser.parse(url)

        assertEquals(SourcePlatform.BMS_PRIMARY, parsed.platform)
        assertEquals("Coolie", parsed.movieTitle)
        assertEquals("chennai", parsed.citySlug)
        assertEquals("ET00395817", parsed.eventCode)
        assertEquals("20261218", parsed.extractedDateCode)
    }

    @Test
    fun `parses District movie URL cleanly`() {
        val url = "https://www.district.in/movies/vidamuyarchi-movie-tickets-in-chennai-MV173421"
        val parsed = MovieUrlParser.parse(url)

        assertEquals(SourcePlatform.DISTRICT, parsed.platform)
        assertEquals("Vidamuyarchi", parsed.movieTitle)
        assertEquals("chennai", parsed.citySlug)
        assertEquals("MV173421", parsed.eventCode)
    }
}
