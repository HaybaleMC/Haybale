plugins {
    java
}

dependencies {
    compileOnly(project(":haybale-compat-test-plugin"))
}

paperPluginYaml {
    name = "HaybaleLegacyTest"
    main = "io.haybale.legacytest.HaybaleLegacyTestPlugin"
    authors = listOf("Haybale")
    foliaSupported = false
    dependencies {
        server("HaybaleCompatTest", xyz.jpenilla.resourcefactory.paper.PaperPluginYaml.Load.BEFORE, true)
    }
}
