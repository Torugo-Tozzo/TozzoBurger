package uk.tozzo.app.core.session

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class SessionModule {
    @Binds
    abstract fun loginService(impl: SessionRepository): LoginService

    @Binds
    abstract fun signOutService(impl: SessionRepository): SignOutService

    @Binds
    abstract fun profileRefresher(impl: SessionRepository): ProfileRefresher
}
