package vermin.app.components;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import vermin.core.Build;

class VMFormat {

	private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern( "yyyy-MM-dd HH:mm:ss" ).withZone( ZoneId.systemDefault() );

	private VMFormat() {}

	static String timestamp( final Instant instant ) {
		return instant == null ? null : TIMESTAMP.format( instant );
	}

	static String duration( final Build build ) {
		final Duration d = build == null ? null : build.duration();

		if( d == null ) {
			return null;
		}

		return d.toMinutes() == 0 ? "%s s".formatted( d.toSeconds() ) : "%s m %s s".formatted( d.toMinutes(), d.toSecondsPart() );
	}

	static String commit( final Build build ) {
		return build == null || build.commit() == null ? null : build.commit().substring( 0, Math.min( 8, build.commit().length() ) );
	}
}
