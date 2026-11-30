package vermin.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;

import tools.jackson.core.JacksonException;
import tools.jackson.dataformat.toml.TomlMapper;

/**
 * Reading and writing of vermin's TOML files. Reading goes through Jackson.
 * Writing doesn't, since Jackson's writer can't produce files a human would
 * want to read. Our own files only ever contain strings, integers and one
 * level of tables, and that's all that's supported here.
 */
class Toml {

	private static final TomlMapper MAPPER = new TomlMapper();

	private Toml() {}

	@SuppressWarnings("unchecked")
	static Map<String, Object> parse( final String string ) throws IOException {
		try {
			return MAPPER.readValue( string, Map.class );
		}
		catch( final JacksonException e ) {
			throw new IOException( "Invalid TOML: " + e.getOriginalMessage(), e );
		}
	}

	/**
	 * @return The map as TOML. Null values are left out, and so are tables that end up empty
	 */
	static String format( final Map<String, ?> map ) {
		final StringBuilder b = new StringBuilder();

		map.forEach( ( key, value ) -> {
			if( value != null && !(value instanceof Map) ) {
				appendEntry( b, key, value );
			}
		} );

		map.forEach( ( key, value ) -> {
			if( value instanceof final Map<?, ?> table && table.values().stream().anyMatch( v -> v != null ) ) {
				b.append( "\n[" ).append( key ).append( "]\n" );
				table.forEach( ( k, v ) -> {
					if( v != null ) {
						appendEntry( b, (String)k, v );
					}
				} );
			}
		} );

		return b.toString();
	}

	private static void appendEntry( final StringBuilder b, final String key, final Object value ) {
		b.append( key ).append( " = " );

		switch( value ) {
			case final String s -> appendString( b, s );
			case final Integer i -> b.append( i );
			case final Long l -> b.append( l );
			default -> throw new IllegalArgumentException( "Can't write a %s to TOML".formatted( value.getClass() ) );
		}

		b.append( '\n' );
	}

	private static void appendString( final StringBuilder b, final String s ) {
		b.append( '"' );

		for( int i = 0; i < s.length(); i++ ) {
			final char c = s.charAt( i );

			switch( c ) {
				case '"' -> b.append( "\\\"" );
				case '\\' -> b.append( "\\\\" );
				case '\n' -> b.append( "\\n" );
				case '\r' -> b.append( "\\r" );
				case '\t' -> b.append( "\\t" );
				default -> {
					if( c < 0x20 || c == 0x7f ) {
						b.append( "\\u%04x".formatted( (int)c ) );
					}
					else {
						b.append( c );
					}
				}
			}
		}

		b.append( '"' );
	}

	/**
	 * Writes the file by way of a temporary one, so a reader never sees half a file
	 */
	static void writeAtomically( final Path file, final String content ) throws IOException {
		Files.createDirectories( file.getParent() );
		final Path temp = Files.createTempFile( file.getParent(), ".", ".tmp" );

		try {
			Files.writeString( temp, content, StandardCharsets.UTF_8 );

			try {
				Files.move( temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING );
			}
			catch( final AtomicMoveNotSupportedException e ) {
				Files.move( temp, file, StandardCopyOption.REPLACE_EXISTING );
			}
		}
		finally {
			Files.deleteIfExists( temp );
		}
	}
}
