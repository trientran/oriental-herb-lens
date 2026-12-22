package com.uri.lee.dl.feature.browse

import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val browseModule = module {
    viewModelOf(::BrowseViewModel)
}
