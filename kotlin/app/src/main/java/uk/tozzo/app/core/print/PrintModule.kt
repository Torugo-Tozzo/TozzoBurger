package uk.tozzo.app.core.print

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PrintModule {
    @Binds
    abstract fun printerStore(impl: DataStorePrinterStore): PrinterStore

    @Binds
    abstract fun printerLink(impl: BlePrinterLink): PrinterLink
}
