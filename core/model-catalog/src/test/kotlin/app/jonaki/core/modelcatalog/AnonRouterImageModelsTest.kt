package app.jonaki.core.modelcatalog

import org.junit.Assert.assertEquals
import org.junit.Test

class AnonRouterImageModelsTest {
    @Test
    fun keepsOnlyImageModelsItServesWithTheirPrice() {
        val catalog = """{"models":[
            {"id":"alibaba/z-image-turbo","displayName":"Z-Image Turbo","primaryModality":"image","callable":true,"unitPriceUsd":0.0115},
            {"id":"meta/muse-image-edit","displayName":"Muse Edit","primaryModality":"image","callable":false,"unitPriceUsd":0.021},
            {"id":"openai/gpt","displayName":"GPT","primaryModality":"text","callable":true}
        ]}"""

        assertEquals(
            listOf(ImageModelInfo(id = "alibaba/z-image-turbo", name = "Z-Image Turbo", usdPerImage = 0.0115)),
            AnonRouterImageModels.parse(catalog),
        )
    }

    @Test
    fun anotherShapeGivesNoModels() {
        assertEquals(emptyList<ImageModelInfo>(), AnonRouterImageModels.parse("""{"error":"no"}"""))
        assertEquals(emptyList<ImageModelInfo>(), AnonRouterImageModels.parse("not json"))
    }
}
