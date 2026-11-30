package vermin.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a string into command line arguments, at whitespace. Single and
 * double quotes keep whitespace together. There are no escapes and no
 * variables; this is not a shell.
 */
class Arguments {

	private Arguments() {}

	static List<String> parse( final String string ) {
		final List<String> arguments = new ArrayList<>();

		if( string == null ) {
			return arguments;
		}

		StringBuilder current = null;
		char quote = 0;

		for( final char c : string.toCharArray() ) {
			if( quote != 0 ) {
				if( c == quote ) {
					quote = 0;
				}
				else {
					current.append( c );
				}
			}
			else if( Character.isWhitespace( c ) ) {
				if( current != null ) {
					arguments.add( current.toString() );
					current = null;
				}
			}
			else {
				if( current == null ) {
					current = new StringBuilder();
				}

				if( c == '"' || c == '\'' ) {
					quote = c;
				}
				else {
					current.append( c );
				}
			}
		}

		if( quote != 0 ) {
			throw new IllegalArgumentException( "A quote is never closed" );
		}

		if( current != null ) {
			arguments.add( current.toString() );
		}

		return arguments;
	}
}
